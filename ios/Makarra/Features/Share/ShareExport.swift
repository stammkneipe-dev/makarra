import CoreTransferable
import Photos
import SwiftUI
import UniformTypeIdentifiers

/// The rendered image, PNG data at the format's pixel size. Lives only in memory; the share sheet
/// and "In Fotos sichern" are the only ways it leaves the app (ADR-007).
struct SharedImage: Transferable, Sendable {
    let png: Data
    let size: CGSize

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .png) { $0.png }
            .suggestedFileName("Makarra-Training.png")
    }
}

enum ShareExport {
    /// Renders the canvas at scale 1, so the image is exactly `options.format.size` pixels.
    @MainActor
    static func render(
        background: ShareBackground,
        stats: WorkoutShareStats,
        options: ShareOptions,
        marginRatio: CGFloat = ShareLayout.defaultMarginRatio
    ) -> SharedImage? {
        let renderer = ImageRenderer(content: ShareCanvas(background: background, stats: stats, options: options, marginRatio: marginRatio))
        renderer.scale = 1
        renderer.proposedSize = ProposedViewSize(options.format.size)
        guard let image = renderer.uiImage, let png = image.pngData() else { return nil }
        return SharedImage(png: png, size: CGSize(width: image.size.width * image.scale, height: image.size.height * image.scale))
    }

    enum SaveResult: Equatable {
        case saved
        case denied
        case failed
    }

    /// Asks for add-only access, never read access, then adds the image as a new photo.
    static func saveToPhotos(_ image: SharedImage) async -> SaveResult {
        let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard status == .authorized || status == .limited else { return .denied }
        let data = image.png
        do {
            try await PHPhotoLibrary.shared().performChanges {
                PHAssetCreationRequest.forAsset().addResource(with: .photo, data: data, options: nil)
            }
            return .saved
        } catch {
            return .failed
        }
    }
}
