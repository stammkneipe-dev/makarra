import Testing
import UIKit
@testable import Makarra

private func jpeg(width: CGFloat, height: CGFloat) throws -> Data {
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    let image = UIGraphicsImageRenderer(size: CGSize(width: width, height: height), format: format).image { context in
        UIColor.gray.setFill()
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))
    }
    return try #require(image.jpegData(compressionQuality: 0.8))
}

struct HowToImageLoaderTests {
    @Test func decodesALargeFrameAtTheDisplaySize() throws {
        let image = try #require(HowToImageLoader.downsampled(try jpeg(width: 1600, height: 1200), maxPixels: 400))
        #expect(image.cgImage?.width == 400)
        #expect(image.cgImage?.height == 300)
    }

    @Test func neverUpscalesASmallFrame() throws {
        let image = try #require(HowToImageLoader.downsampled(try jpeg(width: 200, height: 100), maxPixels: 1000))
        #expect(image.cgImage?.width == 200)
        #expect(image.cgImage?.height == 100)
    }

    @Test func rejectsBytesThatAreNoImageAndAZeroSize() throws {
        #expect(HowToImageLoader.downsampled(Data("not a jpeg".utf8), maxPixels: 400) == nil)
        #expect(HowToImageLoader.downsampled(try jpeg(width: 10, height: 10), maxPixels: 0) == nil)
    }
}
