import Foundation
import ImageIO
import UIKit

/// How-to frames from the image CDN, decoded at the size they show (#142). `AsyncImage` keeps the
/// full bitmap of every frame; a few exercises with large JPEGs then cost tens of MB. The bytes still
/// go through `URLCache`; decoded frames sit in a memory cache that the system empties under pressure.
actor HowToImageLoader {
    static let shared = HowToImageLoader()

    private let session: URLSession
    private let cache = NSCache<NSString, UIImage>()

    init(session: URLSession = .shared) {
        self.session = session
        cache.countLimit = 40
    }

    /// The frame at `url`, its longest side at most `maxPixels`; nil when it fails to load or decode.
    func image(at url: URL, maxPixels: Int) async -> UIImage? {
        let key = "\(maxPixels)|\(url.absoluteString)" as NSString
        if let cached = cache.object(forKey: key) { return cached }
        guard let (data, response) = try? await session.data(from: url),
              let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode),
              let image = Self.downsampled(data, maxPixels: maxPixels)
        else { return nil }
        cache.setObject(image, forKey: key)
        return image
    }

    /// Decodes `data` straight to a thumbnail without building the full bitmap first. Never upscales.
    nonisolated static func downsampled(_ data: Data, maxPixels: Int) -> UIImage? {
        let sourceOptions: [CFString: Any] = [kCGImageSourceShouldCache: false]
        guard maxPixels > 0, let source = CGImageSourceCreateWithData(data as CFData, sourceOptions as CFDictionary) else { return nil }
        let thumbnailOptions: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPixels,
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, thumbnailOptions as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }
}
