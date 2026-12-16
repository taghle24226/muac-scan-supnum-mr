import Foundation
import AVFoundation
import CoreMedia
import MuacCore

/// Camera state of the standalone capture (Android CameraState).
enum StandaloneCameraState: Equatable { case opening, running, interrupted, error(String) }

/// What the back camera can give for the EXPERIMENTAL standalone ArUco mode (no ARKit).
///
/// Apple publishes the lens distortion (AVCameraCalibrationData.lensDistortionLookupTable) only with depth data, so the
/// mode needs a back camera that streams depth (dual, triple or LiDAR). A single-lens iPhone is reported as
/// NO_DISTORTION: the mode is not offered, nothing is assumed. The table is converted to Brown-Conrady when the camera
/// runs; if the conversion is not precise enough the capture is refused (CONVERSION_IMPRECISE), never approximated.
struct StandaloneCameraInfo {
    var status: CalibrationStatus
    var device: AVCaptureDevice?
    var format: AVCaptureDevice.Format?
    var depthFormat: AVCaptureDevice.Format?

    static func probe(_ cfg: MeasurementConfig.Standalone = MeasurementConfig.default.standalone) -> StandaloneCameraInfo {
        var types: [AVCaptureDevice.DeviceType] = [.builtInDualWideCamera, .builtInDualCamera, .builtInTripleCamera]
        if #available(iOS 15.4, *) { types.insert(.builtInLiDARDepthCamera, at: 0) }
        let depthDevices = AVCaptureDevice.DiscoverySession(deviceTypes: types, mediaType: .video, position: .back).devices
        for d in depthDevices {
            if let (f, df) = pickFormat(d, cfg) { return StandaloneCameraInfo(status: .available, device: d, format: f, depthFormat: df) }
        }
        let any = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back)
        return StandaloneCameraInfo(status: any == nil ? .noCamera : .noDistortion, device: nil, format: nil, depthFormat: nil)
    }

    /// Largest 4:3 video format not wider than maxAnalysisWidthPx that streams depth (hence the calibration data).
    private static func pickFormat(_ d: AVCaptureDevice, _ cfg: MeasurementConfig.Standalone) -> (AVCaptureDevice.Format, AVCaptureDevice.Format)? {
        var best: (AVCaptureDevice.Format, AVCaptureDevice.Format, Int32)?
        for f in d.formats {
            let dim = CMVideoFormatDescriptionGetDimensions(f.formatDescription)
            guard dim.width <= Int32(cfg.maxAnalysisWidthPx), dim.width * 3 == dim.height * 4 else { continue }
            guard CMFormatDescriptionGetMediaSubType(f.formatDescription) == kCVPixelFormatType_420YpCbCr8BiPlanarFullRange else { continue }
            let depth = f.supportedDepthDataFormats.first {
                let t = CMFormatDescriptionGetMediaSubType($0.formatDescription)
                return t == kCVPixelFormatType_DepthFloat32 || t == kCVPixelFormatType_DepthFloat16
            }
            guard let df = depth else { continue }
            if best == nil || dim.width > best!.2 { best = (f, df, dim.width) }
        }
        return best.map { ($0.0, $0.1) }
    }
}

/// One analysed camera image (sensor orientation, landscape) with the calibration valid for it (nil = not known).
struct StandaloneCameraFrame {
    var buffer: CVPixelBuffer
    var timestampMs: Int64
    var calibration: StandaloneAruco.Calibration?
}

/// AVFoundation capture without ARKit: video (YUV full range) plus depth, used ONLY for Apple's factory calibration
/// (intrinsics and lens distortion table); the depth values themselves are never used by this mode.
/// Geometric distortion correction and video stabilisation are switched off so the image keeps the published model;
/// focus is locked after the first kept view. Frames are delivered to `onFrame` on the output queue; late frames are
/// dropped by AVFoundation (alwaysDiscardsLateVideoFrames), and `wantFrame` lets the analysis drop frames while busy.
final class StandaloneCamera: NSObject, AVCaptureVideoDataOutputSampleBufferDelegate, AVCaptureDepthDataOutputDelegate {
    let session = AVCaptureSession()
    private let info: StandaloneCameraInfo
    private let cfg: MeasurementConfig.Standalone
    private let wantFrame: () -> Bool
    private let onFrame: (StandaloneCameraFrame) -> Void
    private let onState: (StandaloneCameraState) -> Void
    private let onCalibrationStatus: (CalibrationStatus) -> Void
    private let sessionQueue = DispatchQueue(label: "muac-standalone-session")
    private let outputQueue = DispatchQueue(label: "muac-standalone-frames", qos: .userInitiated)
    private let video = AVCaptureVideoDataOutput()
    private let depth = AVCaptureDepthDataOutput()
    // Output-queue state.
    private var distortion: [Double]?
    private var reference: (fx: Double, fy: Double, cx: Double, cy: Double, w: Int, h: Int)?
    private var conversionChecked = false
    private var observers: [NSObjectProtocol] = []

    init(info: StandaloneCameraInfo, cfg: MeasurementConfig.Standalone, wantFrame: @escaping () -> Bool,
         onFrame: @escaping (StandaloneCameraFrame) -> Void, onState: @escaping (StandaloneCameraState) -> Void,
         onCalibrationStatus: @escaping (CalibrationStatus) -> Void) {
        self.info = info; self.cfg = cfg; self.wantFrame = wantFrame; self.onFrame = onFrame
        self.onState = onState; self.onCalibrationStatus = onCalibrationStatus
        super.init()
    }

    func start() {
        onState(.opening)
        sessionQueue.async { [self] in
            do { try configure() } catch {
                onState(.error("\(error)")); return
            }
            let nc = NotificationCenter.default
            observers.append(nc.addObserver(forName: .AVCaptureSessionWasInterrupted, object: session, queue: nil) { [weak self] _ in
                self?.onState(.interrupted)
            })
            observers.append(nc.addObserver(forName: .AVCaptureSessionRuntimeError, object: session, queue: nil) { [weak self] n in
                let e = n.userInfo?[AVCaptureSessionErrorKey] as? AVError
                self?.onState(.error("\(e?.code.rawValue ?? -1)"))
            })
            session.startRunning()
            if session.isRunning { onState(.running) }
        }
    }

    func stop() {
        observers.forEach(NotificationCenter.default.removeObserver)
        observers = []
        sessionQueue.async { [session] in if session.isRunning { session.stopRunning() } }
    }

    /// After the first kept view: the focal length must not change any more (focus breathing changes fx, fy).
    func lockFocus() {
        sessionQueue.async { [info] in
            guard let d = info.device, (try? d.lockForConfiguration()) != nil else { return }
            if d.isFocusModeSupported(.locked) { d.focusMode = .locked }
            d.unlockForConfiguration()
        }
    }

    private struct ConfigError: Error, CustomStringConvertible { let description: String }

    private func configure() throws {
        guard let device = info.device, let format = info.format, let depthFormat = info.depthFormat else {
            throw ConfigError(description: "no depth camera")
        }
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        session.sessionPreset = .inputPriority
        let input = try AVCaptureDeviceInput(device: device)
        guard session.canAddInput(input) else { throw ConfigError(description: "input") }
        session.addInput(input)
        video.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarFullRange]
        video.alwaysDiscardsLateVideoFrames = true
        video.setSampleBufferDelegate(self, queue: outputQueue)
        guard session.canAddOutput(video) else { throw ConfigError(description: "video output") }
        session.addOutput(video)
        guard session.canAddOutput(depth) else { throw ConfigError(description: "depth output") }
        session.addOutput(depth)
        depth.isFilteringEnabled = false
        depth.alwaysDiscardsLateDepthData = true
        depth.setDelegate(self, callbackQueue: outputQueue)
        try device.lockForConfiguration()
        device.activeFormat = format
        device.activeDepthDataFormat = depthFormat
        // The published lens model describes the raw optics: Apple's own correction must be off.
        if device.isGeometricDistortionCorrectionSupported { device.isGeometricDistortionCorrectionEnabled = false }
        if device.isFocusModeSupported(.continuousAutoFocus) { device.focusMode = .continuousAutoFocus }
        device.unlockForConfiguration()
        if let c = video.connection(with: .video) {
            if c.isVideoStabilizationSupported { c.preferredVideoStabilizationMode = .off }
            if c.isCameraIntrinsicMatrixDeliverySupported { c.isCameraIntrinsicMatrixDeliveryEnabled = true }
        }
    }

    // MARK: Output queue

    func depthDataOutput(_ output: AVCaptureDepthDataOutput, didOutput depthData: AVDepthData, timestamp: CMTime, connection: AVCaptureConnection) {
        guard !conversionChecked, let cal = depthData.cameraCalibrationData else { return }
        conversionChecked = true
        let m = cal.intrinsicMatrix
        let ref = cal.intrinsicMatrixReferenceDimensions
        let fx = Double(m.columns.0.x), fy = Double(m.columns.1.y), cx = Double(m.columns.2.x), cy = Double(m.columns.2.y)
        guard let table = cal.lensDistortionLookupTable else { onCalibrationStatus(.noDistortion); return }
        let values: [Double] = table.withUnsafeBytes { raw in raw.bindMemory(to: Float.self).map(Double.init) }
        let centre = Point2(Double(cal.lensDistortionCenter.x), Double(cal.lensDistortionCenter.y))
        guard let fit = CameraCalibration.fromLensTable(values, distortionCentre: centre, fx: fx, fy: fy, cx: cx, cy: cy,
                                                        width: Int(ref.width), height: Int(ref.height)) else {
            onCalibrationStatus(.noDistortion); return
        }
        NSLog("MuacStandalone lens fit max error %.3f px (limit %.3f)", fit.maxErrorPx, cfg.maxDistortionConversionErrorPx)
        if fit.maxErrorPx > cfg.maxDistortionConversionErrorPx { onCalibrationStatus(.conversionImprecise); return }
        reference = (fx, fy, cx, cy, Int(ref.width), Int(ref.height))
        distortion = fit.coefficients
        onCalibrationStatus(.available)
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        guard wantFrame(), let buffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        let w = CVPixelBufferGetWidth(buffer), h = CVPixelBufferGetHeight(buffer)
        let ts = Int64(CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sampleBuffer)) * 1000)
        onFrame(StandaloneCameraFrame(buffer: buffer, timestampMs: ts, calibration: calibration(sampleBuffer, w, h)))
    }

    /// Calibration of THIS frame: the per-frame intrinsic matrix (follows focus) when delivered, else the reference one
    /// mapped to the stream; nil until the lens table has been converted (the session then refuses the frame).
    private func calibration(_ sb: CMSampleBuffer, _ w: Int, _ h: Int) -> StandaloneAruco.Calibration? {
        guard let d = distortion, let r = reference else { return nil }
        let k: [Double]
        if let data = CMGetAttachment(sb, key: kCMSampleBufferAttachmentKey_CameraIntrinsicMatrix, attachmentModeOut: nil) as? Data,
           data.count >= MemoryLayout<matrix_float3x3>.size {
            let m = data.withUnsafeBytes { $0.load(as: matrix_float3x3.self) }
            k = [Double(m.columns.0.x), Double(m.columns.1.y), Double(m.columns.2.x), Double(m.columns.2.y)]
        } else {
            k = CameraCalibration.toStream(fx: r.fx, fy: r.fy, cx: r.cx, cy: r.cy, refW: r.w, refH: r.h, streamW: w, streamH: h)
        }
        return StandaloneAruco.Calibration(fx: k[0], fy: k[1], cx: k[2], cy: k[3], distortion: d, source: .factory)
    }
}
