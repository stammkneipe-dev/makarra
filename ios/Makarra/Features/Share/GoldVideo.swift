import AVFoundation
import CoreGraphics
import CoreTransferable
import SwiftUI
import UniformTypeIdentifiers

/// The Gold video (ADR-018): 8 s, 1080×1920, H.264 in MP4. The photo and the gold text stand still;
/// only the sheen moves. SwiftUI renders two stills once, CoreGraphics composites each frame.
struct SharedVideo: Transferable, Sendable {
    let url: URL

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(exportedContentType: .mpeg4Movie) { SentTransferredFile($0.url) }
            .suggestedFileName("Makarra-Training.mp4")
    }
}

enum GoldVideoError: Error, Equatable {
    case render
    case writer(String)
}

enum GoldVideo {
    static let size = ShareFormat.story.size
    static let seconds = 8
    static let framesPerSecond: Int32 = 30

    /// Renders the stills on the main actor, then encodes off it. Cancelling stops between frames.
    @MainActor
    static func export(background: ShareBackground, stats: WorkoutShareStats, options: ShareOptions, goldFont: String?) async throws -> SharedVideo {
        var story = options
        story.format = .story
        story.style = .gold
        let layout = ShareLayout(canvas: size, edge: story.edge, corner: story.corner)
        let base = ShareCanvas(background: background, stats: stats, options: story, goldFont: goldFont, goldMode: .gold(sheen: nil))
        let mask = GoldMaskCanvas(stats: stats, options: story, layout: layout, goldFont: goldFont)
        guard let baseImage = cgImage(base), let maskImage = cgImage(mask).flatMap(grayscale) else { throw GoldVideoError.render }
        let url = URL.temporaryDirectory.appending(path: "Makarra-Gold-\(UUID().uuidString).mp4")
        try await encode(base: baseImage, mask: maskImage, text: layout.statsFrame, to: url)
        return SharedVideo(url: url)
    }

    @MainActor
    private static func cgImage(_ view: some View) -> CGImage? {
        let renderer = ImageRenderer(content: view)
        renderer.scale = 1
        renderer.proposedSize = ProposedViewSize(size)
        return renderer.cgImage
    }

    /// `clip(to:mask:)` wants a grey image without alpha: white where the text is.
    private static func grayscale(_ image: CGImage) -> CGImage? {
        guard let context = CGContext(data: nil, width: image.width, height: image.height, bitsPerComponent: 8, bytesPerRow: 0,
                                      space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue) else { return nil }
        context.setFillColor(gray: 0, alpha: 1)
        context.fill(CGRect(x: 0, y: 0, width: image.width, height: image.height))
        context.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        return context.makeImage()
    }

    private static func encode(base: CGImage, mask: CGImage, text: CGRect, to url: URL) async throws {
        let writer: AVAssetWriter
        do {
            writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        } catch {
            throw GoldVideoError.writer(error.localizedDescription)
        }
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: Int(size.width),
            AVVideoHeightKey: Int(size.height),
            AVVideoCompressionPropertiesKey: [
                AVVideoAverageBitRateKey: 10_000_000,
                AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel,
            ],
        ])
        input.expectsMediaDataInRealTime = false
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
            kCVPixelBufferWidthKey as String: Int(size.width),
            kCVPixelBufferHeightKey as String: Int(size.height),
        ])
        guard writer.canAdd(input) else { throw GoldVideoError.writer("input") }
        writer.add(input)
        guard writer.startWriting() else { throw GoldVideoError.writer(writer.error?.localizedDescription ?? "start") }
        writer.startSession(atSourceTime: .zero)

        do {
            for frame in 0..<(seconds * Int(framesPerSecond)) {
                try Task.checkCancellation()
                while !input.isReadyForMoreMediaData { try await Task.sleep(for: .milliseconds(5)) }
                guard let pool = adaptor.pixelBufferPool, let buffer = draw(frame: frame, base: base, mask: mask, text: text, pool: pool),
                      adaptor.append(buffer, withPresentationTime: CMTime(value: CMTimeValue(frame), timescale: framesPerSecond))
                else { throw GoldVideoError.writer(writer.error?.localizedDescription ?? "frame \(frame)") }
            }
        } catch {
            writer.cancelWriting()
            try? FileManager.default.removeItem(at: url)
            throw error
        }
        input.markAsFinished()
        await writer.finishWriting()
        guard writer.status == .completed else { throw GoldVideoError.writer(writer.error?.localizedDescription ?? "finish") }
    }

    private static func draw(frame: Int, base: CGImage, mask: CGImage, text: CGRect, pool: CVPixelBufferPool) -> CVPixelBuffer? {
        var created: CVPixelBuffer?
        guard CVPixelBufferPoolCreatePixelBuffer(nil, pool, &created) == kCVReturnSuccess, let buffer = created else { return nil }
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        let bounds = CGRect(origin: .zero, size: size)
        guard let context = CGContext(
            data: CVPixelBufferGetBaseAddress(buffer), width: Int(size.width), height: Int(size.height), bitsPerComponent: 8,
            bytesPerRow: CVPixelBufferGetBytesPerRow(buffer), space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
        ) else { return nil }
        context.draw(base, in: bounds)
        if let phase = GoldSheen.phase(at: Double(frame) / Double(framesPerSecond)) {
            context.clip(to: bounds, mask: mask)
            drawSheen(in: context, phase: phase, text: text)
        }
        return buffer
    }

    /// The same band as the still's `SheenBand`, in CoreGraphics' bottom-left coordinates.
    private static func drawSheen(in context: CGContext, phase: Double, text: CGRect) {
        let band = text.width * GoldSheen.bandRatio
        let centerX = text.minX + GoldSheen.bandX(phase: phase, width: text.width) + band / 2
        let center = CGPoint(x: centerX, y: size.height - text.midY)
        let angle = GoldSheen.slantDegrees * .pi / 180
        let axis = CGVector(dx: cos(angle) * band / 2, dy: -sin(angle) * band / 2)
        let colors = [CGColor(gray: 1, alpha: 0), CGColor(gray: 1, alpha: 0.75), CGColor(gray: 1, alpha: 0)]
        guard let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors as CFArray, locations: [0, 0.5, 1]) else { return }
        context.drawLinearGradient(gradient, start: CGPoint(x: center.x - axis.dx, y: center.y - axis.dy),
                                   end: CGPoint(x: center.x + axis.dx, y: center.y + axis.dy), options: [])
    }
}

/// White Gold text on black at the canvas position: the video's sheen mask.
private struct GoldMaskCanvas: View {
    let stats: WorkoutShareStats
    let options: ShareOptions
    let layout: ShareLayout
    let goldFont: String?

    var body: some View {
        ZStack(alignment: .topLeading) {
            Color.black
            GoldOverlay(stats: stats, exercise: options.chosenExercise, fontName: goldFont, mode: .mask)
                .frame(width: layout.statsFrame.width, height: layout.statsFrame.height)
                .offset(x: layout.statsFrame.minX, y: layout.statsFrame.minY)
        }
        .frame(width: layout.canvas.width, height: layout.canvas.height)
        .environment(\.colorScheme, .light)
        .environment(\.dynamicTypeSize, .large)
    }
}
