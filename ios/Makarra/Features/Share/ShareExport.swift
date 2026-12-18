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
        goldFont: String? = nil
    ) -> SharedImage? {
        let canvas = ShareCanvas(background: background, stats: stats, options: options, goldFont: goldFont)
        let renderer = ImageRenderer(content: canvas)
        renderer.scale = 1
        renderer.proposedSize = ProposedViewSize(options.format.size)
        guard let image = renderer.uiImage, let png = image.pngData() else { return nil }
        return SharedImage(png: png, size: CGSize(width: image.size.width * image.scale, height: image.size.height * image.scale))
    }

    /// The recap card at the format's pixel size, same renderer and scale as the workout canvas.
    @MainActor
    static func render(recap: MonthlyRecap, days: [TrainingDay], format: ShareFormat) -> SharedImage? {
        let renderer = ImageRenderer(content: MonthlyRecapCard(recap: recap, days: days, format: format))
        renderer.scale = 1
        renderer.proposedSize = ProposedViewSize(format.size)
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
        let data = image.png
        return await addToPhotos { $0.addResource(with: .photo, data: data, options: nil) }
    }

    /// The Gold video as a new video in the library; same add-only access as the image.
    static func saveToPhotos(_ video: SharedVideo) async -> SaveResult {
        let url = video.url
        return await addToPhotos { $0.addResource(with: .video, fileURL: url, options: nil) }
    }

    /// Long enough to read the permission sheet and write a video; a lost Photos callback ends in `.failed`.
    static let saveTimeout: Duration = .seconds(120)

    private static func addToPhotos(_ add: @escaping @Sendable (PHAssetCreationRequest) -> Void) async -> SaveResult {
        let status: PHAuthorizationStatus
        do {
            status = try await TaskTimeout.value(timeout: saveTimeout) {
                await PHPhotoLibrary.requestAuthorization(for: .addOnly)
            }
        } catch {
            return .failed
        }
        guard status == .authorized || status == .limited else { return .denied }
        do {
            try await TaskTimeout.value(timeout: saveTimeout) {
                try await PHPhotoLibrary.shared().performChanges { add(PHAssetCreationRequest.forAsset()) }
            }
            return .saved
        } catch {
            return .failed
        }
    }
}
