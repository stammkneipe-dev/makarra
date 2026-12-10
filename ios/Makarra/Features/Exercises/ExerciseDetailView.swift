import SwiftUI

/// How to do one exercise: the start and end position as a pausable animation, the steps in German
/// or English, and the video. Loads the exercise by id, so plans and workouts can open it too.
struct ExerciseDetailSheet: View {
    let app: LoginState
    let ref: ExerciseRef
    @Environment(\.dismiss) private var dismiss
    @State private var phase: Phase = .loading

    enum Phase {
        case loading
        case loaded(Exercise)
        case failed(APIError)
    }

    var body: some View {
        NavigationStack {
            Group {
                switch phase {
                case .loading:
                    ProgressView()
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                case .loaded(let exercise):
                    ExerciseDetailView(app: app, exercise: exercise)
                case .failed(let error):
                    ContentUnavailableView {
                        Label("Nicht geladen", systemImage: "wifi.exclamationmark")
                    } description: {
                        Text(error.userMessage)
                    } actions: {
                        Button("Erneut") { Task { await load() } }
                            .buttonStyle(.glass)
                    }
                }
            }
            .background(Color.paper)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Schließen", systemImage: "xmark", role: .close) { dismiss() }
                }
            }
        }
        .task(id: ref) { await load() }
    }

    private func load() async {
        phase = .loading
        do {
            phase = .loaded(try await app.send(.exercise(id: ref.id)))
        } catch {
            phase = .failed(error)
        }
    }
}

struct ExerciseDetailView: View {
    let app: LoginState
    let exercise: Exercise
    @AppStorage(HowToPreference.languageKey) private var language: ExerciseHowTo.Language = .preferred
    @Environment(\.openURL) private var openURL

    var body: some View {
        let howTo = ExerciseHowTo(exercise: exercise)
        List {
            if !howTo.imageURLs.isEmpty {
                Section {
                    PositionAnimation(urls: howTo.imageURLs, name: exercise.displayName)
                        .listRowInsets(EdgeInsets())
                }
                .listRowBackground(Color.surface)
            }
            Section {
                VStack(alignment: .leading, spacing: Theme.Space.unit) {
                    Text(exercise.displayName)
                        .typeRole(.sectionHead)
                        .foregroundStyle(Color.ink)
                    if let subtitle = ExerciseName.englishSubtitle(for: exercise.displayName, english: exercise.name) {
                        Text(subtitle)
                            .typeRole(.subhead)
                            .foregroundStyle(Color.inkSecondary)
                    }
                    if exercise.isOwn {
                        Text(String(localized: "Eigene Übung"))
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkSecondary)
                    }
                    Text(ExerciseCaption.text(exercise))
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                }
                .padding(.vertical, Theme.Space.unit)
                .accessibilityElement(children: .combine)
                if let video = exercise.videoURL.flatMap(URL.init(string:)) {
                    Button("Video ansehen", systemImage: "play.rectangle") { openURL(video) }
                }
            }
            .listRowBackground(Color.surface)
            if exercise.kind != .bike {
                MachineSettingsSection(app: app, exerciseID: exercise.id, name: exercise.displayName)
            }
            if let notes = exercise.notes {
                Section(String(localized: "Notiz")) {
                    Text(notes).typeRole(.body).foregroundStyle(Color.ink)
                }
                .listRowBackground(Color.surface)
            }
            if let shown = howTo.preferredSteps(in: language) {
                StepsSection(steps: shown.steps, howTo: howTo, language: $language)
            }
        }
        .scrollContentBackground(.hidden)
        .navigationTitle(exercise.displayName)
    }
}

private struct StepsSection: View {
    let steps: [String]
    let howTo: ExerciseHowTo
    @Binding var language: ExerciseHowTo.Language

    var body: some View {
        Section {
            if howTo.languages.count > 1 {
                Picker("Sprache", selection: $language) {
                    ForEach(howTo.languages) { Text($0.title).tag($0) }
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
            }
            ForEach(steps.enumerated(), id: \.offset) { index, step in
                Label {
                    Text(step)
                        .typeRole(.body)
                        .foregroundStyle(Color.ink)
                } icon: {
                    Text("\(index + 1)")
                        .typeRole(.footnote)
                        .foregroundStyle(Color.kraftInk)
                        .monospacedDigit()
                }
                .accessibilityElement(children: .combine)
                .accessibilityLabel("Schritt \(index + 1): \(step)")
            }
        } header: {
            Text("Ausführung")
        }
        .listRowBackground(Color.surface)
    }
}

/// Start and end position, alternating like a GIF. A button pauses it, the choice persists, and
/// Reduce Motion shows the frames side by side instead.
private struct PositionAnimation: View {
    let urls: [URL]
    let name: String
    @AppStorage(HowToPreference.pausedKey) private var paused = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var pausedFrame = 0

    var body: some View {
        Group {
            if reduceMotion {
                HStack(spacing: Theme.Space.row) {
                    ForEach(urls.enumerated(), id: \.offset) { index, url in
                        Frame(url: url, label: label(index))
                    }
                }
                .padding(Theme.Space.row)
            } else {
                TimelineView(.periodic(from: .now, by: ExerciseHowTo.frameSeconds)) { context in
                    let index = paused ? pausedFrame : ExerciseHowTo.frame(at: context.date, count: urls.count)
                    ZStack {
                        ForEach(urls.enumerated(), id: \.offset) { offset, url in
                            Frame(url: url, label: label(offset))
                                .opacity(offset == index ? 1 : 0)
                        }
                    }
                    .animation(.easeInOut(duration: 0.25), value: index)
                    .onChange(of: paused) { _, isPaused in
                        if isPaused { pausedFrame = index }
                    }
                }
                .overlay(alignment: .bottomTrailing) {
                    Button(paused ? "Abspielen" : "Pausieren", systemImage: paused ? "play.fill" : "pause.fill") {
                        paused.toggle()
                    }
                    .labelStyle(.iconOnly)
                    .buttonStyle(.glass)
                    .buttonBorderShape(.circle)
                    .controlSize(.large)
                    .padding(Theme.Space.row)
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Bewegungsablauf \(name)")
    }

    private func label(_ index: Int) -> String {
        index == 0 ? String(localized: "Startposition") : String(localized: "Endposition")
    }
}

private struct Frame: View {
    let url: URL
    let label: String

    @Environment(\.displayScale) private var displayScale
    @State private var width: CGFloat = 0
    @State private var phase = Phase.loading

    private enum Phase {
        case loading
        case loaded(UIImage)
        case failed
    }

    /// The decoded size: the frame's width in pixels, so a 1500 px JPEG on a 390 pt screen stays small.
    private var maxPixels: Int { Int((width * displayScale).rounded(.up)) }

    var body: some View {
        Group {
            switch phase {
            case .loaded(let image):
                Image(uiImage: image).resizable().scaledToFit()
            case .failed:
                Image(systemName: "photo")
                    .foregroundStyle(Color.inkTertiary)
                    .frame(maxWidth: .infinity, minHeight: 160)
            case .loading:
                ProgressView()
                    .frame(maxWidth: .infinity, minHeight: 160)
            }
        }
        .frame(maxWidth: .infinity)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .task(id: "\(maxPixels)|\(url.absoluteString)") {
            guard maxPixels > 0 else { return }
            let image = await HowToImageLoader.shared.image(at: url, maxPixels: maxPixels)
            guard !Task.isCancelled else { return }
            phase = image.map(Phase.loaded) ?? .failed
        }
        .accessibilityLabel(label)
    }
}

/// The small "i" next to an exercise name. Opens the how-to sheet.
struct ExerciseInfoButton: View {
    let exerciseID: String
    let name: String
    let open: (ExerciseRef) -> Void

    var body: some View {
        Button { open(ExerciseRef(id: exerciseID)) } label: {
            // The frame inside the label, so the 44 pt are the hit area and not only the layout (#204).
            Label("Ausführung \(name)", systemImage: "info.circle")
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .foregroundStyle(Color.inkSecondary)
    }
}
