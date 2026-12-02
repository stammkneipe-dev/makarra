import PhotosUI
import SwiftUI

/// Close, format, text colour, mark and corner, as glass controls over the photo.
struct ShareTopBar: View {
    @Binding var options: ShareOptions
    let close: () -> Void

    var body: some View {
        GlassEffectContainer(spacing: Theme.Space.row) {
            HStack(spacing: Theme.Space.row) {
                Button("Schließen", systemImage: "xmark", action: close)
                    .labelStyle(.iconOnly)
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                Spacer()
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
                    // Submenus, so each list shows what it sets; inline sections drop their titles.
                    Picker("Textfarbe", selection: $options.tint) {
                        ForEach(OverlayTint.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.menu)
                    Picker("Logo", selection: markBinding) {
                        ForEach(LockupMark.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.menu)
                } label: {
                    Label("Farbe", systemImage: options.tint == .white ? "circle" : "circle.fill")
                        .labelStyle(.iconOnly)
                }
                .buttonStyle(.glass)
                .buttonBorderShape(.circle)
                .accessibilityLabel("Farbe: Text \(options.tint.title), Logo \(options.mark.title)")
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

    private var markBinding: Binding<LockupMark> {
        Binding(get: { options.mark }, set: { options.chosenMark = $0 })
    }

    private var cornerBinding: Binding<LockupCorner> {
        Binding(get: { options.corner }, set: { options.chosenCorner = $0 })
    }
}

/// Photo source, stats edge, and the two ways out: share sheet and "In Fotos sichern".
struct ShareBottomBar: View {
    @Binding var options: ShareOptions
    @Binding var libraryItem: PhotosPickerItem?
    let rendered: SharedImage?
    /// Nil where the device has no camera, such as the simulator.
    let camera: (() -> Void)?
    let plain: (ShareBackground) -> Void
    let save: () -> Void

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
                        .tint(Color.kraft)
                    }
                }
                .controlSize(.large)
            }
        }
        .padding(.horizontal, Theme.Space.edge)
        .padding(.bottom, Theme.Space.row)
    }
}
