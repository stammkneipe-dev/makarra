import PhotosUI
import SwiftUI

/// Full-screen editor for the workout photo (ADR-007): pick a photo or a plain background, swipe
/// through the styles, pick the exercise, colour, corner and format, then share or save. The preview is the
/// export canvas scaled to fit; nothing is uploaded or kept after the editor closes.
struct WorkoutShareEditor: View {
    @State private var model: WorkoutShareModel
    @State private var options = ShareOptions()
    @State private var background: ShareBackground = .dark
    @State private var backgroundRevision = 0
    @State private var rendered: SharedImage?
    @State private var libraryItem: PhotosPickerItem?
    @State private var showingCamera = false
    @State private var saveResult: ShareExport.SaveResult?
    @Environment(\.dismiss) private var dismiss

    init(workout: StrengthWorkout, durationSeconds: Int?, app: LoginState) {
        _model = State(initialValue: WorkoutShareModel(workout: workout, durationSeconds: durationSeconds, app: app))
    }

    private var styles: [ShareStyle] { ShareStyle.available(model.stats) }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            TabView(selection: $options.style) {
                ForEach(styles) { style in
                    ScaledCanvas(background: background, stats: model.stats, options: withStyle(style))
                        .padding(.horizontal, Theme.Space.edge)
                        // Room below the canvas for the page dots, so they never cover the stats.
                        .padding(.bottom, Theme.Space.section * 2)
                        .tag(style)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: styles.count > 1 ? .always : .never))
            .indexViewStyle(.page(backgroundDisplayMode: .always))
            .padding(.vertical, Theme.Space.row)
        }
        .safeAreaInset(edge: .top) {
            ShareTopBar(options: $options, stats: model.stats, close: { dismiss() })
        }
        .safeAreaInset(edge: .bottom) {
            ShareBottomBar(
                options: $options,
                libraryItem: $libraryItem,
                rendered: rendered,
                camera: CameraPicker.isAvailable ? { showingCamera = true } : nil,
                plain: { setBackground($0) },
                save: { Task { await save() } }
            )
        }
        // Controls float over the photo on black, whatever the app's appearance.
        .environment(\.colorScheme, .dark)
        .tint(.white)
        .task { await model.load() }
        .task(id: renderKey) { rendered = ShareExport.render(background: background, stats: model.stats, options: options) }
        .onChange(of: styles) { _, available in
            if !available.contains(options.style) { options.style = .minimal }
        }
        .onChange(of: libraryItem) { _, item in
            guard let item else { return }
            Task { await loadLibrary(item) }
        }
        .fullScreenCover(isPresented: $showingCamera) {
            CameraPicker { setBackground(.photo(Self.prepared($0))) }
                .ignoresSafeArea()
        }
        .alert(saveTitle, isPresented: saveAlertShown) {
            Button("OK") { saveResult = nil }
        } message: {
            Text(saveMessage)
        }
    }

    private func withStyle(_ style: ShareStyle) -> ShareOptions {
        var copy = options
        copy.style = style
        return copy
    }

    private struct RenderKey: Equatable {
        let options: ShareOptions
        let stats: WorkoutShareStats
        let background: Int
    }

    private var renderKey: RenderKey { RenderKey(options: options, stats: model.stats, background: backgroundRevision) }

    private func setBackground(_ next: ShareBackground) {
        background = next
        backgroundRevision += 1
        if let tint = next.suggestedTint { options.tint = tint }
    }

    private func loadLibrary(_ item: PhotosPickerItem) async {
        guard let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data) else { return }
        setBackground(.photo(Self.prepared(image)))
        libraryItem = nil
    }

    /// Camera photos are 24 MP; twice the story height is plenty and keeps rendering quick.
    private static func prepared(_ image: UIImage) -> UIImage {
        let longest: CGFloat = 2 * ShareFormat.story.size.height
        let pixels = CGSize(width: image.size.width * image.scale, height: image.size.height * image.scale)
        let factor = min(1, longest / max(pixels.width, pixels.height))
        guard factor < 1 else { return image }
        return image.preparingThumbnail(of: CGSize(width: pixels.width * factor, height: pixels.height * factor)) ?? image
    }

    private func save() async {
        guard let rendered else { return }
        saveResult = await ShareExport.saveToPhotos(rendered)
    }

    private var saveAlertShown: Binding<Bool> {
        Binding(get: { saveResult != nil }, set: { if !$0 { saveResult = nil } })
    }

    private var saveTitle: String {
        switch saveResult {
        case .saved: "In Fotos gesichert"
        case .denied: "Kein Zugriff auf Fotos"
        case .failed, nil: "Nicht gesichert"
        }
    }

    private var saveMessage: String {
        switch saveResult {
        case .saved: "Das Bild liegt jetzt in deiner Mediathek."
        case .denied: "Erlaube Makarra in den Einstellungen, Fotos hinzuzufügen."
        case .failed, nil: "Das Bild konnte nicht gesichert werden. Versuch es noch einmal."
        }
    }
}

/// The export canvas scaled into the space it gets, keeping its aspect ratio.
private struct ScaledCanvas: View {
    let background: ShareBackground
    let stats: WorkoutShareStats
    let options: ShareOptions

    var body: some View {
        let size = options.format.size
        GeometryReader { proxy in
            let scale = min(proxy.size.width / size.width, proxy.size.height / size.height)
            ShareCanvas(background: background, stats: stats, options: options)
                .scaleEffect(scale, anchor: .topLeading)
                .frame(width: size.width * scale, height: size.height * scale, alignment: .topLeading)
                .clipShape(.rect(cornerRadius: Theme.Radius.card))
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Vorschau, Stil \(options.style.title)")
        .accessibilityHint("Wische nach links oder rechts für einen anderen Stil.")
    }
}
