import Observation
import SwiftUI

/// One row of the builder: whatever the catalog or the proposal sent, by id only for equality.
struct BuilderExercise: Identifiable, Equatable {
    let row: any ExerciseRow
    var matchedMuscles: [Muscle] = []
    var lastUsedOn: CalendarDate?

    var id: String { row.id }

    static func == (left: BuilderExercise, right: BuilderExercise) -> Bool { left.id == right.id }
}

/// The session builder (issue #285): tapped muscles in, a ranked proposal out, editable before it
/// starts as a normal live workout. The server ranks; this model only holds the selection and list.
@MainActor
@Observable
final class SessionBuilderModel {
    enum Phase: Equatable {
        case idle
        case loading
        case failed(APIError)
        case loaded(BodyMapSelection)
    }

    let id = UUID()
    let app: LoginState
    var selection = BodyMapSelection()
    private(set) var phase: Phase = .idle
    private(set) var proposal: [BuilderExercise] = []

    init(app: LoginState) {
        self.app = app
    }

    var canLoad: Bool { !selection.isEmpty && phase != .loading }
    var canStart: Bool { !proposal.isEmpty }
    var exercises: [any ExerciseRow] { proposal.map(\.row) }

    func load() async {
        guard canLoad else { return }
        let requested = selection
        phase = .loading
        do {
            let response = try await app.send(.sessionProposal(muscles: requested.ordered))
            proposal = response.proposal.map {
                BuilderExercise(row: $0.exercise, matchedMuscles: $0.matchedMuscles, lastUsedOn: $0.lastUsedOn)
            }
            phase = .loaded(requested)
        } catch {
            phase = .failed(error)
        }
    }

    func remove(_ item: BuilderExercise) {
        proposal.removeAll { $0.id == item.id }
    }

    /// Adds one exercise from the catalog; an exercise already in the list stays once.
    func add<Row: ExerciseRow>(_ exercise: Row) {
        guard !proposal.contains(where: { $0.id == exercise.id }) else { return }
        proposal.append(BuilderExercise(row: exercise))
    }

    /// Swaps in place, so the position the user saw stays.
    func replace<Row: ExerciseRow>(_ item: BuilderExercise, with exercise: Row) {
        guard exercise.id != item.id else { return }
        var updated = proposal.filter { $0.id != exercise.id }
        guard let index = updated.firstIndex(of: item) else { return }
        updated[index] = BuilderExercise(row: exercise)
        proposal = updated
    }
}

extension SessionBuilderModel: Identifiable {}

/// The builder as a sheet over the Kraft tab: body map, proposal, swap or remove, then start.
struct SessionBuilderSheet: View {
    @Bindable var model: SessionBuilderModel
    let start: ([any ExerciseRow]) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var swapping: BuilderExercise?
    @State private var adding = false
    @State private var reviewing = false

    private var app: LoginState { model.app }

    var body: some View {
        NavigationStack {
            ScrollView {
                BodyMapView(selection: $model.selection)
                    .disabled(model.phase == .loading)
                    .padding(.horizontal, Theme.Space.edge)
                    .padding(.vertical, Theme.Space.cardGap)
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle("Muskelgruppen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
            }
            .safeAreaInset(edge: .bottom) { suggestionBar }
            .navigationDestination(isPresented: $reviewing) { review }
        }
        .presentationDetents([.large])
    }

    private var suggestionBar: some View {
        VStack(spacing: Theme.Space.row) {
            if case .failed(let error) = model.phase {
                Text(error.userMessage)
                    .typeRole(.subhead)
                    .foregroundStyle(Color.danger)
            }
            Button {
                Task {
                    if model.phase != .loaded(model.selection) { await model.load() }
                    reviewing = model.phase == .loaded(model.selection)
                }
            } label: {
                HStack {
                    if model.phase == .loading { ProgressView() }
                    Text("Übungen vorschlagen")
                }
                .frame(maxWidth: .infinity, minHeight: 32)
            }
            .disabled(!model.canLoad)
            .accessibilityIdentifier("session-proposal-load")
        }
        .builderBar()
    }

    private var review: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.Space.cardGap) {
                Text(model.selection.ordered.map { String(localized: $0.label) }.joined(separator: " · "))
                    .typeRole(.sectionHead)
                    .foregroundStyle(Color.ink)
                if model.proposal.isEmpty {
                    Text("Keine Übung gefunden. Wähle andere Muskeln oder füge eine Übung hinzu.")
                        .typeRole(.callout)
                        .foregroundStyle(Color.inkSecondary)
                }
                ForEach(model.proposal) { item in row(item) }
                Button {
                    adding = true
                } label: {
                    Label("Übung hinzufügen", systemImage: "plus")
                        .font(.headline)
                        .foregroundStyle(Color.ink)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(Color.surface, in: .rect(cornerRadius: Theme.Radius.card))
                        .contentShape(.rect)
                }
                .buttonStyle(.plain)
            }
            .padding(Theme.Space.edge)
        }
        .background(Color.paper)
        .navigationTitle("Vorschlag")
        .navigationBarTitleDisplayMode(.inline)
        .safeAreaInset(edge: .bottom) { startBar }
        .sheet(item: $swapping) { item in
            ExercisePicker(app: app) { model.replace(item, with: $0) }
        }
        .sheet(isPresented: $adding) {
            ExercisePicker(app: app) { model.add($0) }
        }
    }

    private func row(_ item: BuilderExercise) -> some View {
        HStack(alignment: .top, spacing: Theme.Space.cardGap) {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(item.row.displayName)
                    .typeRole(.body)
                    .foregroundStyle(Color.ink)
                let matched = item.matchedMuscles.map { String(localized: $0.label) }
                Text(matched.isEmpty ? ExerciseCaption.text(item.row) : matched.joined(separator: " · "))
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
            }
            Spacer()
            Menu {
                Button("Tauschen", systemImage: "arrow.triangle.2.circlepath") { swapping = item }
                Button("Entfernen", systemImage: "trash", role: .destructive) { model.remove(item) }
            } label: {
                Image(systemName: "ellipsis.circle")
                    .frame(width: 44, height: 44)
            }
            .accessibilityLabel("Optionen für \(item.row.displayName)")
        }
        .padding(Theme.Space.cardPad)
        .background(Color.surface, in: .rect(cornerRadius: Theme.Radius.card))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("session-proposal-\(item.id)")
    }

    private var startBar: some View {
        Button {
            start(model.exercises)
            dismiss()
        } label: {
            Label("Training starten", systemImage: "play.fill")
                .frame(maxWidth: .infinity, minHeight: 32)
        }
        .disabled(!model.canStart)
        .accessibilityIdentifier("session-builder-start")
        .builderBar()
    }
}

private extension View {
    func builderBar() -> some View {
        self
            .font(.headline)
            .buttonStyle(BuilderButtonStyle())
            .padding(.horizontal, Theme.Space.edge)
            .padding(.vertical, Theme.Space.row)
            .background(Color.paper)
    }
}

private struct BuilderButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .multilineTextAlignment(.center)
            .padding(.horizontal, Theme.Space.cardGap)
            .padding(.vertical, Theme.Space.row)
            .foregroundStyle(enabled ? Color.white : Color.inkSecondary)
            .background(enabled ? Color.kraftFill : Color.hairline, in: .rect(cornerRadius: Theme.Radius.card))
            .opacity(configuration.isPressed ? 0.85 : 1)
    }
}
