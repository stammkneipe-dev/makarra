import PhotosUI
import SwiftUI

/// Close, Minimal's exercise, format, text colour and corner, as glass controls over the photo.
struct ShareTopBar: View {
    @Binding var options: ShareOptions
    let stats: WorkoutShareStats
    let close: () -> Void

    var body: some View {
        GlassEffectContainer(spacing: Theme.Space.row) {
            HStack(spacing: Theme.Space.row) {
                Button("Schließen", systemImage: "xmark", action: close)
                    .labelStyle(.iconOnly)
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                Spacer()
                if options.style == .minimal, stats.exercises.count > 1, let featured = stats.featured(options.chosenExercise) {
                    Menu {
                        Picker("Übung", selection: exerciseBinding(featured)) {
                            ForEach(stats.exercises) { Text($0.name).tag($0.id) }
                        }
                    } label: {
                        Label(featured.name, systemImage: "dumbbell")
                            .labelStyle(.iconOnly)
                    }
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                    .accessibilityLabel("Übung: \(featured.name)")
                }
                Menu {
                    Picker("Format", selection: $options.format) {
                        ForEach(ShareFormat.allCases) { Text($0.title).tag($0) }
                    }
                } label: {
                    Label(options.format.title, systemImage: "aspectratio")
                        .labelStyle(.titleAndIcon)
                }
                .buttonSizing(.fitted)
                .buttonStyle(.glass)
                .accessibilityLabel("Format: \(options.format.title)")
                Menu {
                    Picker("Textfarbe", selection: $options.tint) {
                        ForEach(OverlayTint.allCases) { Text($0.title).tag($0) }
                    }
                } label: {
                    Label("Textfarbe", systemImage: options.tint == .white ? "circle" : "circle.fill")
                        .labelStyle(.iconOnly)
                }
                .buttonStyle(.glass)
                .buttonBorderShape(.circle)
                .accessibilityLabel("Textfarbe: \(options.tint.title)")
                Menu {
                    Picker("Logo-Ecke", selection: cornerBinding) {
                        ForEach(LockupCorner.allCases) { corner in
                            Label(corner.title, systemImage: corner.symbol).tag(corner)
                        }
                    }
                } label: {
                    Label("Logo-Ecke", systemImage: options.corner.symbol)
                        .labelStyle(.iconOnly)
                }
                .buttonStyle(.glass)
                .buttonBorderShape(.circle)
                .accessibilityLabel("Logo-Ecke: \(options.corner.title)")
            }
        }
        .padding(.horizontal, Theme.Space.edge)
        .padding(.top, Theme.Space.row)
    }

    private func exerciseBinding(_ featured: WorkoutShareStats.TopExercise) -> Binding<String> {
        Binding(get: { featured.id }, set: { options.chosenExercise = $0 })
    }

    private var cornerBinding: Binding<LockupCorner> {
        Binding(get: { options.corner }, set: { options.chosenCorner = $0 })
    }
}

/// Photo source, stats edge, and the ways out below: `ShareImageRow`, or `GoldExportRow` on Gold.
struct ShareBottomBar<Exports: View>: View {
    @Binding var options: ShareOptions
    @Binding var libraryItem: PhotosPickerItem?
    /// Nil where the device has no camera, such as the simulator.
    let camera: (() -> Void)?
    let plain: (ShareBackground) -> Void
    @ViewBuilder let exports: () -> Exports

    var body: some View {
        GlassEffectContainer(spacing: Theme.Space.row) {
            VStack(spacing: Theme.Space.cardGap) {
                HStack(spacing: Theme.Space.row) {
                    Menu {
                        if let camera {
                            Button("Kamera", systemImage: "camera", action: camera)
                        }
                        Button("Papier", systemImage: "doc") { plain(.paper) }
                        Button("Dunkel", systemImage: "moon") { plain(.dark) }
                    } label: {
                        Label("Hintergrund", systemImage: "camera")
                            .labelStyle(.iconOnly)
                    }
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                    PhotosPicker(selection: $libraryItem, matching: .images, photoLibrary: .shared()) {
                        Label("Foto wählen", systemImage: "photo.on.rectangle")
                            .labelStyle(.iconOnly)
                    }
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                    Spacer()
                    Picker("Werte", selection: $options.edge) {
                        ForEach(OverlayEdge.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    .fixedSize()
                    .glassEffect(.regular, in: .capsule)
                }
                exports()
            }
        }
        .padding(.horizontal, Theme.Space.edge)
        .padding(.bottom, Theme.Space.row)
    }
}

/// The two ways out of every style but Gold: "In Fotos sichern" and the share sheet.
struct ShareImageRow: View {
    let rendered: SharedImage?
    let save: () -> Void

    var body: some View {
        HStack(spacing: Theme.Space.row) {
            Button(action: save) {
                Label("In Fotos sichern", systemImage: "square.and.arrow.down")
                    .lineLimit(1)
            }
            .labelStyle(.titleAndIcon)
            .buttonSizing(.flexible)
            .buttonStyle(.glass)
            .disabled(rendered == nil)
            if let rendered {
                ShareLink(item: rendered, preview: SharePreview("Training", image: Image(.plateMark))) {
                    Label("Teilen", systemImage: "square.and.arrow.up")
                        .lineLimit(1)
                }
                .labelStyle(.titleAndIcon)
                .buttonSizing(.fitted)
                .buttonStyle(.glassProminent)
                .tint(Color.kraftFill)
            }
        }
        .controlSize(.large)
    }
}
