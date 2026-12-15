import Foundation
#if canImport(CommonCrypto)
import CommonCrypto
#endif

// Research sessions (Android core/io: Json.kt, Png.kt, SessionArchive.kt; core/data/PinHasher.kt).
// Same files and the same JSON text as Kotlin, so research/scripts/read_session_zip.py reads both.

/// Tiny JSON writer, same output as Kotlin `Json.write`: maps keep their order (use `JsonObject`), doubles use
/// "%.9g" with trailing zeros removed, non-finite numbers are null.
public struct JsonObject {
    public var entries: [(String, Any?)]
    public init(_ entries: [(String, Any?)] = []) { self.entries = entries }
    public subscript(key: String) -> Any? {
        get { entries.first { $0.0 == key }?.1 ?? nil }
        set {
            if let i = entries.firstIndex(where: { $0.0 == key }) { entries[i].1 = newValue } else { entries.append((key, newValue)) }
        }
    }
}

public enum Json {
    public static func write(_ value: Any?) -> String {
        var out = ""
        append(&out, value, 0)
        return out
    }

    private static func append(_ sb: inout String, _ value: Any?, _ indent: Int) {
        guard let v = unwrap(value) else { sb += "null"; return }
        switch v {
        case let b as Bool: sb += b ? "true" : "false"
        case let i as Int: sb += String(i)
        case let i as Int64: sb += String(i)
        case let i as Int32: sb += String(i)
        case let d as Double: sb += d.isFinite ? trim(String(format: "%.9g", d)) : "null"
        case let f as Float: append(&sb, Double(f), indent)
        case let s as String: string(&sb, s)
        case let o as JsonObject:
            sb += "{"
            for (i, (k, val)) in o.entries.enumerated() {
                if i > 0 { sb += "," }
                sb += "\n" + String(repeating: " ", count: indent + 1)
                string(&sb, k); sb += ": "
                append(&sb, val, indent + 1)
            }
            if !o.entries.isEmpty { sb += "\n" + String(repeating: " ", count: indent) }
            sb += "}"
        case let a as [Any?]:
            sb += "["
            for (i, x) in a.enumerated() { if i > 0 { sb += ", " }; append(&sb, x, indent + 1) }
            sb += "]"
        case let a as [Double]: append(&sb, a.map { $0 as Any? }, indent)
        case let a as [Int]: append(&sb, a.map { $0 as Any? }, indent)
        case let a as [String]: append(&sb, a.map { $0 as Any? }, indent)
        default: preconditionFailure("unsupported JSON value \(type(of: v))")
        }
    }

    /// Optional wrapped in Any (Any? holding .none) -> nil.
    private static func unwrap(_ v: Any?) -> Any? {
        guard let v else { return nil }
        let m = Mirror(reflecting: v)
        if m.displayStyle == .optional { return m.children.first.map { unwrap($0.value) } ?? nil }
        return v
    }

    /// Removes trailing zeros of %g output and writes the exponent without padding (Kotlin Json.trim).
    private static func trim(_ s: String) -> String {
        let parts = s.split(whereSeparator: { $0 == "e" || $0 == "E" }).map(String.init)
        var m = parts[0]
        if m.contains(".") {
            while m.hasSuffix("0") { m.removeLast() }
            if m.hasSuffix(".") { m.removeLast() }
        }
        if parts.count > 1, let e = Int(parts[1]) { return "\(m)e\(e)" }
        return m
    }

    private static func string(_ sb: inout String, _ s: String) {
        sb += "\""
        for c in s.unicodeScalars {
            switch c {
            case "\"": sb += "\\\""
            case "\\": sb += "\\\\"
            case "\n": sb += "\\n"
            case "\r": sb += "\\r"
            case "\t": sb += "\\t"
            default:
                if c.value < 0x20 { sb += String(format: "\\u%04x", c.value) } else { sb.unicodeScalars.append(c) }
            }
        }
        sb += "\""
    }
}

/// CRC-32 (ZIP, PNG).
public enum Crc32 {
    private static let table: [UInt32] = (0..<256).map { n -> UInt32 in
        var c = UInt32(n)
        for _ in 0..<8 { c = c & 1 != 0 ? 0xEDB8_8320 ^ (c >> 1) : c >> 1 }
        return c
    }
    public static func checksum(_ parts: [UInt8]...) -> UInt32 {
        var c: UInt32 = 0xFFFF_FFFF
        for data in parts { for b in data { c = table[Int((c ^ UInt32(b)) & 0xFF)] ^ (c >> 8) } }
        return c ^ 0xFFFF_FFFF
    }
}

private extension Array where Element == UInt8 {
    mutating func be32(_ v: UInt32) { append(contentsOf: [UInt8(v >> 24), UInt8((v >> 16) & 0xFF), UInt8((v >> 8) & 0xFF), UInt8(v & 0xFF)]) }
    mutating func le16(_ v: Int) { append(contentsOf: [UInt8(v & 0xFF), UInt8((v >> 8) & 0xFF)]) }
    mutating func le32(_ v: UInt32) { append(contentsOf: [UInt8(v & 0xFF), UInt8((v >> 8) & 0xFF), UInt8((v >> 16) & 0xFF), UInt8(v >> 24)]) }
}

/// Minimal 16-bit greyscale PNG writer (raw depth in mm, confidence), like Kotlin `Png.gray16`. The image data uses
/// uncompressed deflate blocks (valid zlib stream): no dependency, readable by OpenCV `IMREAD_UNCHANGED`.
public enum Png {
    public static func gray16(width: Int, height: Int, values: [Int]) -> [UInt8] {
        precondition(values.count == width * height, "size mismatch")
        var raw: [UInt8] = []
        raw.reserveCapacity(height * (1 + 2 * width))
        for y in 0..<height {
            raw.append(0)   // filter: none
            for x in 0..<width {
                let v = Swift.min(Swift.max(values[y * width + x], 0), 0xFFFF)
                raw.append(UInt8(v >> 8)); raw.append(UInt8(v & 0xFF))
            }
        }
        var ihdr: [UInt8] = []
        ihdr.be32(UInt32(width)); ihdr.be32(UInt32(height))
        ihdr += [16, 0, 0, 0, 0]   // bit depth 16, greyscale, compression, filter, interlace
        var out: [UInt8] = [0x89, 0x50, 0x4E, 0x47, 13, 10, 26, 10]
        chunk(&out, "IHDR", ihdr)
        chunk(&out, "IDAT", zlibStored(raw))
        chunk(&out, "IEND", [])
        return out
    }

    /// zlib stream made of stored (uncompressed) deflate blocks.
    static func zlibStored(_ data: [UInt8]) -> [UInt8] {
        var out: [UInt8] = [0x78, 0x01]
        var i = 0
        repeat {
            let n = Swift.min(65535, data.count - i)
            out.append(i + n >= data.count ? 1 : 0)
            out.le16(n); out.le16(~n & 0xFFFF)
            out += data[i..<(i + n)]
            i += n
        } while i < data.count
        var a: UInt32 = 1, b: UInt32 = 0
        for x in data { a = (a + UInt32(x)) % 65521; b = (b + a) % 65521 }
        out.be32((b << 16) | a)
        return out
    }

    private static func chunk(_ out: inout [UInt8], _ type: String, _ data: [UInt8]) {
        out.be32(UInt32(data.count))
        let t = Array(type.utf8)
        out += t; out += data
        out.be32(Crc32.checksum(t, data))
    }
}

/// ZIP writer with stored (uncompressed) entries and a fixed date (1980-01-01, like Kotlin), so identical sessions
/// give identical bytes. Images are already compressed (JPEG); depth maps are small.
public struct ZipWriter {
    private var data: [UInt8] = []
    private var central: [UInt8] = []
    private var count = 0
    public init() {}

    public mutating func add(_ name: String, _ bytes: [UInt8]) {
        let n = Array(name.utf8)
        let crc = Crc32.checksum(bytes)
        let offset = UInt32(data.count)
        // DOS time 00:00, date 1980-01-01 (0x0021); flag 0x0800 = UTF-8 names.
        func header(_ sig: UInt32, central c: Bool) -> [UInt8] {
            var h: [UInt8] = []
            h.le32(sig)
            if c { h.le16(20) }                      // version made by
            h.le16(20); h.le16(0x0800); h.le16(0)    // version needed, flags, method: stored
            h.le16(0); h.le16(0x0021)                // time, date
            h.le32(crc); h.le32(UInt32(bytes.count)); h.le32(UInt32(bytes.count))
            h.le16(n.count); h.le16(0)               // name length, extra length
            if c { h.le16(0); h.le16(0); h.le16(0); h.le32(0); h.le32(offset) }   // comment, disk, attrs, offset
            return h + n
        }
        data += header(0x0403_4B50, central: false) + bytes
        central += header(0x0201_4B50, central: true)
        count += 1
    }

    public func finish() -> [UInt8] {
        var end: [UInt8] = []
        end.le32(0x0605_4B50); end.le16(0); end.le16(0)
        end.le16(count); end.le16(count)
        end.le32(UInt32(central.count)); end.le32(UInt32(data.count)); end.le16(0)
        return data + central + end
    }
}

/// Raw research session (Kotlin SessionArchive, format_version 1): everything needed to recompute a measurement off
/// the phone (research/notebooks/03_geometrie.ipynb) and to train the correction.
///
///     session.json                metadata, child (age, sex), result, tape MUAC, frame list
///     frames/00.jpg               keyframe, sensor orientation, full resolution
///     frames/00_depth.png         raw depth, 16-bit grey, millimetres (0 = no data)
///     frames/00_confidence.png    raw depth confidence, 16-bit grey, 0-255
///     frames/00.json              intrinsics, pose (mm, quaternion), theta, landmarks, live estimates
public enum SessionArchive {
    public static let formatVersion = 1
    public static let arcoreConvention = "ARCore camera->world, camera looks along -Z, +Y up, sensor image orientation"
    /// ARKit uses the same camera axes as ARCore (ios/MuacApp/Sources/Services/ImageUtils.swift).
    public static let arkitConvention = "ARKit camera->world, camera looks along -Z, +Y up, sensor image orientation"

    public struct Frame {
        public var index: Int
        public var timestampMs: Int64
        public var jpeg: [UInt8]?
        public var imageWidth: Int
        public var imageHeight: Int
        public var intrinsics: Intrinsics
        public var pose: Pose
        public var thetaRad: Double?
        public var shoulder: Landmark?
        public var elbow: Landmark?
        public var wrist: Landmark?
        public var depthWidth = 0
        public var depthHeight = 0
        public var depthMm: [Int]?
        public var confidence: [Int]?
        public var extra = JsonObject()
        public init(index: Int, timestampMs: Int64, jpeg: [UInt8]?, imageWidth: Int, imageHeight: Int, intrinsics: Intrinsics,
                    pose: Pose, thetaRad: Double?, shoulder: Landmark?, elbow: Landmark?, wrist: Landmark?,
                    depthWidth: Int = 0, depthHeight: Int = 0, depthMm: [Int]? = nil, confidence: [Int]? = nil,
                    extra: JsonObject = JsonObject()) {
            self.index = index; self.timestampMs = timestampMs; self.jpeg = jpeg
            self.imageWidth = imageWidth; self.imageHeight = imageHeight; self.intrinsics = intrinsics; self.pose = pose
            self.thetaRad = thetaRad; self.shoulder = shoulder; self.elbow = elbow; self.wrist = wrist
            self.depthWidth = depthWidth; self.depthHeight = depthHeight; self.depthMm = depthMm; self.confidence = confidence
            self.extra = extra
        }
    }

    public static func write(metadata: JsonObject, frames: [Frame], convention: String = arcoreConvention) -> [UInt8] {
        var zip = ZipWriter()
        var meta = JsonObject([("format_version", formatVersion)])
        meta.entries += metadata.entries
        meta["frames"] = frames.map { String(format: "%02d", $0.index) }
        zip.add("session.json", Array(Json.write(meta).utf8))
        for f in frames {
            let stem = String(format: "frames/%02d", f.index)
            if let j = f.jpeg { zip.add("\(stem).jpg", j) }
            if let d = f.depthMm { zip.add("\(stem)_depth.png", Png.gray16(width: f.depthWidth, height: f.depthHeight, values: d)) }
            if let c = f.confidence { zip.add("\(stem)_confidence.png", Png.gray16(width: f.depthWidth, height: f.depthHeight, values: c)) }
            zip.add("\(stem).json", Array(Json.write(frameJson(f, convention)).utf8))
        }
        return zip.finish()
    }

    private static func lm(_ l: Landmark?) -> Any? {
        l.map { JsonObject([("x", $0.point.x), ("y", $0.point.y), ("visibility", $0.visibility)]) }
    }

    private static func frameJson(_ f: Frame, _ convention: String) -> JsonObject {
        let k = f.intrinsics
        return JsonObject([
            ("index", f.index),
            ("timestamp_ms", f.timestampMs),
            ("image_size", [f.imageWidth, f.imageHeight]),
            ("depth_size", f.depthMm != nil ? [f.depthWidth, f.depthHeight] as Any? : nil),
            ("intrinsics", JsonObject([("fx", k.fx), ("fy", k.fy), ("cx", k.cx), ("cy", k.cy), ("width", k.width), ("height", k.height)])),
            ("pose", JsonObject([
                ("translation_mm", [f.pose.translation.x, f.pose.translation.y, f.pose.translation.z]),
                ("rotation_xyzw", [f.pose.rotation.x, f.pose.rotation.y, f.pose.rotation.z, f.pose.rotation.w]),
                ("convention", convention),
            ])),
            ("theta_rad", f.thetaRad),
            ("landmarks_px", JsonObject([("left_shoulder", lm(f.shoulder)), ("left_elbow", lm(f.elbow)), ("left_wrist", lm(f.wrist))])),
            ("extra", f.extra),
        ])
    }
}

/// Research-mode PIN: only a salted PBKDF2-HMAC-SHA256 hash is stored, same format as Kotlin PinHasher:
/// "pbkdf2$<iterations>$<salt b64>$<hash b64>".
public enum PinHasher {
    public static let minLength = 4
    static let iterations = 120_000
    static let keyBytes = 32

    public static func isValidPin(_ pin: String) -> Bool { pin.count >= minLength && pin.allSatisfy { $0.isASCII && $0.isNumber } }

    public static func hash(_ pin: String) -> String? {
        guard isValidPin(pin) else { return nil }
        var salt = [UInt8](repeating: 0, count: 16)
        var rng = SystemRandomNumberGenerator()
        for i in salt.indices { salt[i] = UInt8.random(in: 0...255, using: &rng) }
        guard let h = derive(pin, salt, iterations) else { return nil }
        return "pbkdf2$\(iterations)$\(Data(salt).base64EncodedString())$\(Data(h).base64EncodedString())"
    }

    public static func verify(_ pin: String, _ stored: String) -> Bool {
        let parts = stored.split(separator: "$", omittingEmptySubsequences: false).map(String.init)
        guard parts.count == 4, parts[0] == "pbkdf2", let it = Int(parts[1]), it > 0,
              let salt = Data(base64Encoded: parts[2]), let expected = Data(base64Encoded: parts[3]),
              let actual = derive(pin, [UInt8](salt), it) else { return false }
        // Constant-time comparison.
        guard actual.count == expected.count else { return false }
        var diff: UInt8 = 0
        for (a, b) in zip(actual, expected) { diff |= a ^ b }
        return diff == 0
    }

    static func derive(_ pin: String, _ salt: [UInt8], _ iterations: Int) -> [UInt8]? {
        #if canImport(CommonCrypto)
        var out = [UInt8](repeating: 0, count: keyBytes)
        let pw = Array(pin.utf8)
        let status = pw.withUnsafeBufferPointer { p in
            CCKeyDerivationPBKDF(CCPBKDFAlgorithm(kCCPBKDF2), p.baseAddress.map { UnsafeRawPointer($0).assumingMemoryBound(to: Int8.self) },
                                 pw.count, salt, salt.count, CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256), UInt32(iterations),
                                 &out, out.count)
        }
        return status == kCCSuccess ? out : nil
        #else
        return nil
        #endif
    }
}
