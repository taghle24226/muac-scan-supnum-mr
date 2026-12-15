import Foundation

/// Integer rectangle [left, right) x [top, bottom), clipped to the image by `clip`.
public struct Roi: Equatable {
    public var left: Int, top: Int, right: Int, bottom: Int
    public init(_ left: Int, _ top: Int, _ right: Int, _ bottom: Int) {
        self.left = left; self.top = top; self.right = right; self.bottom = bottom
    }
    public var isEmpty: Bool { right <= left || bottom <= top }
    public func clip(width: Int, height: Int) -> Roi { Roi(max(0, left), max(0, top), min(width, right), min(height, bottom)) }
}

/// Blur and brightness checks on the luminance plane. The Laplacian uses the 3x3 kernel
/// [0 1 0; 1 -4 1; 0 1 0] (OpenCV Laplacian ksize 1), so `minBlurVariance` keeps its meaning.
public enum ImageQuality {
    /// Variance of the Laplacian over the ROI (interior pixels only). nil if the ROI is too small.
    public static func laplacianVariance(gray: [Float], width: Int, height: Int, roi: Roi) -> Double? {
        let r = roi.clip(width: width, height: height)
        let x0 = max(r.left, 1), x1 = min(r.right, width - 1)
        let y0 = max(r.top, 1), y1 = min(r.bottom, height - 1)
        if x1 <= x0 || y1 <= y0 { return nil }
        var sum = 0.0, sum2 = 0.0
        var n = 0
        for y in y0..<y1 {
            let row = y * width
            for x in x0..<x1 {
                let i = row + x
                let l = Double(gray[i - 1] + gray[i + 1] + gray[i - width] + gray[i + width] - 4 * gray[i])
                sum += l
                sum2 += l * l
                n += 1
            }
        }
        let mean = sum / Double(n)
        return sum2 / Double(n) - mean * mean
    }

    /// Mean luminance over the ROI, or nil if empty.
    public static func meanBrightness(gray: [Float], width: Int, height: Int, roi: Roi) -> Double? {
        let r = roi.clip(width: width, height: height)
        if r.isEmpty { return nil }
        var sum = 0.0
        for y in r.top..<r.bottom { for x in r.left..<r.right { sum += Double(gray[y * width + x]) } }
        return sum / Double((r.right - r.left) * (r.bottom - r.top))
    }
}

/// Sleeve detection from a per-pixel class map (selfie_multiclass_256x256). Returns the fraction of "clothes"
/// pixels among "body skin" + "clothes" pixels in the band |(p-M).u| <= halfHeightPx, |(p-M).n| <= halfWidthPx.
/// The class map may be at a lower resolution than the image: coordinates are scaled by the size ratio.
public enum SleeveAnalyzer {
    public static func clothesFraction(classMap: [Int], mapWidth: Int, mapHeight: Int, imageWidth: Int, imageHeight: Int,
                                       arm: ArmFrame, halfHeightPx: Double, halfWidthPx: Double,
                                       skinClass: Int, clothesClass: Int) -> Double? {
        let hist = classHistogram(classMap: classMap, mapWidth: mapWidth, mapHeight: mapHeight, imageWidth: imageWidth,
                                  imageHeight: imageHeight, arm: arm, halfHeightPx: halfHeightPx, halfWidthPx: halfWidthPx)
        let skin = skinClass < hist.count ? hist[skinClass] : 0
        let clothes = clothesClass < hist.count ? hist[clothesClass] : 0
        let total = skin + clothes
        return total == 0 ? nil : Double(clothes) / Double(total)
    }

    /// Number of pixels of each class (index = class id, 0...maxClass) in the band around M.
    public static func classHistogram(classMap: [Int], mapWidth: Int, mapHeight: Int, imageWidth: Int, imageHeight: Int,
                                      arm: ArmFrame, halfHeightPx: Double, halfWidthPx: Double, maxClass: Int = 5) -> [Int] {
        precondition(classMap.count == mapWidth * mapHeight, "size mismatch")
        let sx = Double(imageWidth) / Double(mapWidth)
        let sy = Double(imageHeight) / Double(mapHeight)
        let r = halfHeightPx + halfWidthPx
        let x0 = max(0, Int((arm.mid.x - r) / sx))
        let x1 = min(mapWidth - 1, Int((arm.mid.x + r) / sx) + 1)
        let y0 = max(0, Int((arm.mid.y - r) / sy))
        let y1 = min(mapHeight - 1, Int((arm.mid.y + r) / sy) + 1)
        var hist = [Int](repeating: 0, count: maxClass + 1)
        if x1 < x0 || y1 < y0 { return hist }
        for y in y0...y1 {
            for x in x0...x1 {
                let rel = Point2((Double(x) + 0.5) * sx - arm.mid.x, (Double(y) + 0.5) * sy - arm.mid.y)
                if abs(rel.dot(arm.axis)) > halfHeightPx || abs(rel.dot(arm.normal)) > halfWidthPx { continue }
                let c = classMap[y * mapWidth + x]
                if c >= 0 && c <= maxClass { hist[c] += 1 }
            }
        }
        return hist
    }
}
