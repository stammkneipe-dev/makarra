import SwiftUI

/// What the Gold page exports.
enum GoldExportKind: String, CaseIterable, Identifiable, Sendable {
    case image
    case video

    var id: Self { self }

    var title: String {
        switch self {
        case .image: "Bild"
        case .video: "Video"
        }
    }
}

/// The video export, which takes a few seconds and is started on demand.
enum GoldVideoState: Equatable {
    case idle
    case rendering
    case ready(URL)
    case failed

    var video: SharedVideo? {
        if case .ready(let url) = self { SharedVideo(url: url) } else { nil }
    }
}

/// Shown over the Gold preview without a verified proof: no purchase page, only a note.
struct GoldLockBadge: View {
    var body: some View {
        VStack(spacing: Theme.Space.row) {
            Image(systemName: "lock.fill")
                .font(.system(size: 64, weight: .semibold))
            Text("Kommt bald")
                .font(.system(size: 56, weight: .bold, design: .serif))
        }
        .foregroundStyle(GoldOverlay.gradient)
        .padding(48)
        .background(.black.opacity(0.55), in: .rect(cornerRadius: 40))
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Gold gesperrt, kommt bald")
    }
}

/// The export row of the Gold page: Bild or Video, then save and share.
struct GoldExportRow: View {
    @Binding var kind: GoldExportKind
    let image: SharedImage?
    let video: GoldVideoState
    let makeVideo: () -> Void
    let save: () -> Void

    var body: some View {
        VStack(spacing: Theme.Space.cardGap) {
            Picker("Export", selection: $kind) {
                ForEach(GoldExportKind.allCases) { Text($0.title).tag($0) }
            }
            .pickerStyle(.segmented)
            .glassEffect(.regular, in: .capsule)
            HStack(spacing: Theme.Space.row) {
                switch kind {
                case .image:
                    saveButton(disabled: image == nil)
                    if let image { shareLink(item: image) }
                case .video:
                    switch video {
                    case .idle, .failed:
                        Button(action: makeVideo) {
                            Label(video == .failed ? "Erneut versuchen" : "Video erstellen", systemImage: "film")
                                .lineLimit(1)
                        }
                        .labelStyle(.titleAndIcon)
                        .buttonSizing(.flexible)
                        .buttonStyle(.glassProminent)
                        .tint(Color.kraftFill)
                    case .rendering:
                        ProgressView("Video wird erstellt")
                            .frame(maxWidth: .infinity)
                    case .ready:
                        saveButton(disabled: false)
                        if let shared = video.video { shareLink(item: shared) }
                    }
                }
            }
            .controlSize(.large)
        }
    }

    private func saveButton(disabled: Bool) -> some View {
        Button(action: save) {
            Label("In Fotos sichern", systemImage: "square.and.arrow.down")
                .lineLimit(1)
        }
        .labelStyle(.titleAndIcon)
        .buttonSizing(.flexible)
        .buttonStyle(.glass)
        .disabled(disabled)
    }

    private func shareLink(item: some Transferable) -> some View {
        ShareLink(item: item, preview: SharePreview("Training", image: Image(.plateMark))) {
            Label("Teilen", systemImage: "square.and.arrow.up")
                .lineLimit(1)
        }
        .labelStyle(.titleAndIcon)
        .buttonSizing(.fitted)
        .buttonStyle(.glassProminent)
        .tint(Color.kraftFill)
    }
}
