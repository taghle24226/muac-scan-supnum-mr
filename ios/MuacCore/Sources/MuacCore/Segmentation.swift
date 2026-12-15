import Foundation

/// Mask clean-up in pure Swift: morphological opening then closing with an elliptic kernel, then the
/// 8-connected component containing M (else the largest one). Same behaviour as OpenCV getStructuringElement
/// (MORPH_ELLIPSE) + morphologyEx with default borders (pixels outside the image are ignored).
public enum MaskOps {
    /// OpenCV's elliptic structuring element as (dx, dy) offsets from the anchor.
    public static func ellipseKernel(size: Int) -> [(Int, Int)] {
        precondition(size >= 1, "kernel size >= 1")
        let r = size / 2
        let c = size / 2
        var offsets: [(Int, Int)] = []
        let invR2 = r > 0 ? 1.0 / Double(r * r) : 0.0
        for i in 0..<size {
            let dy = i - r
            // Kotlin Math.round rounds half up: floor(x + 0.5).
            let dx = r > 0 ? Int((Double(c) * (Double(r * r - dy * dy) * invR2).squareRoot() + 0.5).rounded(.down)) : 0
            let j1 = max(c - dx, 0)
            let j2 = min(c + dx + 1, size)
            if j1 < j2 { for j in j1..<j2 { offsets.append((j - c, dy)) } }
        }
        return offsets
    }

    public static func erode(_ m: [Bool], _ w: Int, _ h: Int, _ k: [(Int, Int)]) -> [Bool] { morph(m, w, h, k, erode: true) }
    public static func dilate(_ m: [Bool], _ w: Int, _ h: Int, _ k: [(Int, Int)]) -> [Bool] { morph(m, w, h, k, erode: false) }

    private static func morph(_ m: [Bool], _ w: Int, _ h: Int, _ k: [(Int, Int)], erode: Bool) -> [Bool] {
        var out = [Bool](repeating: false, count: m.count)
        for y in 0..<h {
            for x in 0..<w {
                var v = erode
                for (dx, dy) in k {
                    let xx = x + dx, yy = y + dy
                    if xx < 0 || yy < 0 || xx >= w || yy >= h { continue }
                    let p = m[yy * w + xx]
                    if erode && !p { v = false; break }
                    if !erode && p { v = true; break }
                }
                out[y * w + x] = v
            }
        }
        return out
    }

    public static func open(_ m: [Bool], _ w: Int, _ h: Int, size: Int) -> [Bool] {
        let k = ellipseKernel(size: size)
        return dilate(erode(m, w, h, k), w, h, k)
    }

    public static func close(_ m: [Bool], _ w: Int, _ h: Int, size: Int) -> [Bool] {
        let k = ellipseKernel(size: size)
        return erode(dilate(m, w, h, k), w, h, k)
    }

    /// Keeps the 8-connected component containing `point`; if the point is background, the largest.
    public static func componentContaining(_ m: [Bool], _ w: Int, _ h: Int, point: Point2) -> [Bool] {
        var labels = [Int](repeating: 0, count: m.count)
        var sizes: [Int] = [0]
        var stack = [Int](repeating: 0, count: m.count)
        for start in m.indices {
            if !m[start] || labels[start] != 0 { continue }
            let label = sizes.count
            var top = 0
            stack[top] = start; top += 1
            labels[start] = label
            var count = 0
            while top > 0 {
                top -= 1
                let i = stack[top]
                count += 1
                let x = i % w, y = i / w
                for dy in -1...1 {
                    for dx in -1...1 {
                        let xx = x + dx, yy = y + dy
                        if xx < 0 || yy < 0 || xx >= w || yy >= h { continue }
                        let j = yy * w + xx
                        if m[j] && labels[j] == 0 { labels[j] = label; stack[top] = j; top += 1 }
                    }
                }
            }
            sizes.append(count)
        }
        if sizes.count == 1 { return m }
        let px = Int(point.x), py = Int(point.y)
        var keep = (px >= 0 && px < w && py >= 0 && py < h) ? labels[py * w + px] : 0
        if keep == 0 { keep = (1..<sizes.count).max { sizes[$0] < sizes[$1] }! }
        return labels.map { $0 == keep }
    }

    /// Full clean-up.
    public static func clean(_ m: [Bool], _ w: Int, _ h: Int, mid: Point2, kernelSize: Int) -> [Bool] {
        componentContaining(close(open(m, w, h, size: kernelSize), w, h, size: kernelSize), w, h, point: mid)
    }

    public static func toFloatMask(_ m: [Bool], _ w: Int, _ h: Int) -> FloatMask {
        FloatMask(width: w, height: h, data: m.map { $0 ? 1 : 0 })
    }

    /// Preserves sigmoid probabilities along the cleaned contour and its one-pixel outer ring.
    /// The interior floor keeps closed pinholes from stopping the width scan.
    public static func softMaskFromLogits(logits: [Float], cleanMask: [Bool], width: Int, height: Int,
                                          logitThreshold: Double = 0.0, edgeThreshold: Double = 0.5) -> FloatMask {
        precondition(logits.count == width * height && cleanMask.count == width * height)
        let support = dilate(cleanMask, width, height, ellipseKernel(size: 3))
        let minInside = Float(edgeThreshold + 1e-3)
        var out = [Float](repeating: 0, count: logits.count)
        for i in logits.indices where support[i] {
            let z = min(max(Double(logits[i]) - logitThreshold, -30.0), 30.0)
            let p = Float(1.0 / (1.0 + exp(-z)))
            out[i] = cleanMask[i] ? max(p, minInside) : p
        }
        return FloatMask(width: width, height: height, data: out)
    }
}

/// MobileSAM pre/post-processing, identical to SamPredictor / ResizeLongestSide. The image resize itself is done by
/// the caller (iOS: Core Graphics) to `resizedSize`.
public enum SamTransforms {
    public static let pixelMean: [Float] = [123.675, 116.28, 103.53]
    public static let pixelStd: [Float] = [58.395, 57.12, 57.375]
    public static let labelNegative: Float = 0
    public static let labelPositive: Float = 1
    public static let labelBoxTopLeft: Float = 2
    public static let labelBoxBottomRight: Float = 3
    public static let labelPadding: Float = -1

    /// Size after resizing so that the longest side equals `target` (ResizeLongestSide).
    public static func resizedSize(width: Int, height: Int, target: Int) -> (Int, Int) {
        let scale = Double(target) / Double(max(width, height))
        return (Int((Double(width) * scale + 0.5).rounded(.down)), Int((Double(height) * scale + 0.5).rounded(.down)))
    }

    /// Normalised, zero-padded CHW tensor [1, 3, target, target] from an already resized ARGB image (UInt32 0xAARRGGBB).
    public static func toTensor(argb: [UInt32], width: Int, height: Int, target: Int) -> [Float] {
        precondition(width <= target && height <= target, "resize first")
        let plane = target * target
        var t = [Float](repeating: 0, count: 3 * plane)
        for y in 0..<height {
            for x in 0..<width {
                let p = argb[y * width + x]
                let o = y * target + x
                t[o] = (Float((p >> 16) & 0xFF) - pixelMean[0]) / pixelStd[0]
                t[plane + o] = (Float((p >> 8) & 0xFF) - pixelMean[1]) / pixelStd[1]
                t[2 * plane + o] = (Float(p & 0xFF) - pixelMean[2]) / pixelStd[2]
            }
        }
        return t
    }

    public struct Prompts {
        public var points: [Point2]
        public var labels: [Float]
        public var box: [Double]
    }

    /// Prompts from the arm frame, in original image coordinates.
    public static func armPrompts(arm: ArmFrame, config: MeasurementConfig.Landmarks, estimatedWidthPx: Double? = nil) -> Prompts {
        let w = estimatedWidthPx ?? (config.initialWidthFractionOfArmLength * arm.lengthPx)
        let pos = arm.pointsAlong(config.positivePromptFractions)
        let neg = config.useNegativePrompts ? arm.negativePrompts(estimatedWidthPx: w, factor: config.negativePromptWidthFactor) : []
        return Prompts(points: pos + neg,
                       labels: [Float](repeating: labelPositive, count: pos.count) + [Float](repeating: labelNegative, count: neg.count),
                       box: arm.boundingBox(marginFraction: config.boxMarginFraction))
    }

    /// Decoder inputs point_coords [1, N, 2] and point_labels [1, N] in the resized frame: points, then the box
    /// as two corners labelled 2 and 3 (SAM ONNX convention).
    public static func decoderPoints(prompts: Prompts, width: Int, height: Int, target: Int) -> (coords: [Float], labels: [Float]) {
        let (nw, nh) = resizedSize(width: width, height: height, target: target)
        let sx = Double(nw) / Double(width)
        let sy = Double(nh) / Double(height)
        var coords: [Float] = []
        var labels: [Float] = []
        for (i, p) in prompts.points.enumerated() {
            coords.append(Float(p.x * sx)); coords.append(Float(p.y * sy)); labels.append(prompts.labels[i])
        }
        let b = prompts.box
        coords.append(Float(b[0] * sx)); coords.append(Float(b[1] * sy)); labels.append(labelBoxTopLeft)
        coords.append(Float(b[2] * sx)); coords.append(Float(b[3] * sy)); labels.append(labelBoxBottomRight)
        return (coords, labels)
    }

    /// Best of the multimask outputs 1..3 by predicted IoU (SamPredictor multimask_output=True).
    public static func bestMaskIndex(iouPredictions: [Float]) -> Int {
        precondition(iouPredictions.count == 4, "expected 4 mask tokens")
        return (1...3).max { iouPredictions[$0] < iouPredictions[$1] }!
    }

    /// Binary mask (true = arm) from one [h, w] logit plane of the decoder output.
    public static func binaryMask(logits: [Float], index: Int, width: Int, height: Int, threshold: Double) -> [Bool] {
        let plane = width * height
        let off = index * plane
        return (0..<plane).map { Double(logits[off + $0]) > threshold }
    }
}
