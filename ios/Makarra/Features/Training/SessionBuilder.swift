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
        case loaded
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
        phase = .loading
        do {
            let response = try await app.send(.sessionProposal(muscles: selection.ordered))
            proposal = response.proposal.map {
                BuilderExercise(row: $0.exercise, matchedMuscles: $0.matchedMuscles, lastUsedOn: $0.lastUsedOn)
            }
            phase = .loaded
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
        guard let index = proposal.firstIndex(where: { $0.id == item.id }) else { return }
        proposal.removeAll { $0.id == exercise.id }
        proposal.insert(BuilderExercise(row: exercise), at: min(index, proposal.count))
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

    private var app: LoginState { model.app }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Theme.Space.section) {
                    BodyMapView(selection: $model.selection)
                    proposalSection
                }
                .padding(Theme.Space.edge)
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
            .safeAreaInset(edge: .bottom) { startBar }
            .sheet(item: $swapping) { item in
                ExercisePicker(app: app) { exercise in
                    model.replace(item, with: exercise)
                }
            }
            .sheet(isPresented: $adding) {
                ExercisePicker(app: app) { exercise in
                    model.add(exercise)
                }
            }
        }
    }

    @ViewBuilder private var proposalSection: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            HStack {
                Text("Vorschlag")
                    .typeRole(.sectionHead)
                Spacer()
                Button(model.proposal.isEmpty ? "Vorschlag laden" : "Neu vorschlagen") {
                    Task { await model.load() }
                }
                .buttonStyle(.glass)
                .disabled(!model.canLoad)
                .accessibilityIdentifier("session-proposal-load")
            }
            switch model.phase {
            case .idle:
                Text("Tippe die Muskelgruppen an, die du heute trainieren willst.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            case .loading:
                ProgressView()
            case .failed(let error):
                VStack(alignment: .leading, spacing: Theme.Space.row) {
                    Text(error.userMessage)
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                    Button("Erneut") { Task { await model.load() } }
                        .buttonStyle(.glass)
                }
            case .loaded where model.proposal.isEmpty:
                Text("Keine Übung gefunden. Wähle andere Muskeln oder füge eine Übung hinzu.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            case .loaded:
                ForEach(model.proposal) { item in
                    row(item)
                }
                Button("Übung hinzufügen", systemImage: "plus") { adding = true }
                    .buttonStyle(.glass)
            }
        }
    }

    private func row(_ item: BuilderExercise) -> some View {
        HStack(alignment: .top, spacing: Theme.Space.cardGap) {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(item.row.displayName)
                    .typeRole(.body)
                    .foregroundStyle(Color.ink)
                Text(ExerciseCaption.text(item.row))
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
                if !item.matchedMuscles.isEmpty {
                    Text(item.matchedMuscles.map { String(localized: $0.label) }.joined(separator: " · "))
                        .typeRole(.caption)
                        .foregroundStyle(Color.kraft)
                }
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
                .frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.glassProminent)
        .tint(Color.kraftFill)
        .disabled(!model.canStart)
        .padding(Theme.Space.edge)
        .background(.bar)
        .accessibilityIdentifier("session-builder-start")
    }
}
