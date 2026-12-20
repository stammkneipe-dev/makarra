import SwiftUI

/// "Übung tauschen" in the live workout (issue #276): the API's ranked suggestions, the cached
/// catalog filtered by primary muscle when offline, and the whole catalog while searching.
struct SwapExerciseSheet: View {
    let app: LoginState
    let exercise: WorkoutDraft.DraftExercise
    let pick: (any ExerciseRow) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var suggestions: [ExerciseSuggestion] = []
    @State private var offline = false
    @State private var loading = true
    @State private var query = ""
    @State private var gymOnly = true
    @State private var serverList: [ExerciseSummary]?
    @State private var filterFailed = false

    var body: some View {
        NavigationStack {
            List {
                if trimmedQuery.isEmpty {
                    suggestionsSection
                } else {
                    searchSection
                }
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle("Übung tauschen")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $query, prompt: "Übung suchen")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
            }
            .safeAreaInset(edge: .top, spacing: 0) {
                if app.gymStore.active != nil {
                    Toggle("Nur mein Gym", isOn: $gymOnly)
                        .typeRole(.subhead)
                        .padding(.horizontal, Theme.Space.edge)
                        .padding(.vertical, Theme.Space.row)
                        .background(Color.paper)
                }
            }
            .task {
                await app.exerciseCatalog.load(using: app)
                await app.gymStore.load(using: app)
                await reloadGymList()
                await load()
            }
            .onChange(of: gymOnly) { _, _ in Task { await reloadGymList() } }
        }
    }

    private func reloadGymList() async {
        guard gymOnly, app.gymStore.active != nil else {
            serverList = nil
            filterFailed = false
            return
        }
        do {
            serverList = try await app.send(.exerciseSummaries(includeArchived: false, gymActive: true)).exercises
            filterFailed = false
        } catch {
            serverList = nil
            filterFailed = true
        }
    }

    private var trimmedQuery: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

    @ViewBuilder private var suggestionsSection: some View {
        if loading {
            Section { ProgressView() }
        } else if offline {
            Section {
                ForEach(offlineExercises) { candidate in
                    row(candidate, shared: nil, lastUsedOn: nil)
                }
            } header: {
                Text("Ähnliche Übungen")
            } footer: {
                Text("Offline: Übungen mit demselben Hauptmuskel aus dem gespeicherten Katalog.")
            }
        } else if suggestions.isEmpty {
            Section {
                ContentUnavailableView {
                    Label("Keine ähnliche Übung", systemImage: "magnifyingglass")
                } description: {
                    Text("Such eine Übung im ganzen Katalog.")
                }
            }
        } else {
            Section("Ähnliche Übungen") {
                ForEach(suggestions.filter { $0.exercise.mode == exercise.mode }) { suggestion in
                    row(suggestion.exercise, shared: suggestion.sharedSecondary, lastUsedOn: suggestion.lastUsedOn)
                }
            }
        }
    }

    private var searchSection: some View {
        Section("Katalog") {
            ForEach(ExerciseSearch.filter(searchSource, query: query)) { candidate in
                row(candidate, shared: nil, lastUsedOn: nil)
            }
        }
    }

    /// Only what a swap can take: not bike, same set mode as the live entry (issue #276).
    private var compatible: [ExerciseSummary] {
        app.exerciseCatalog.attachable.filter { $0.mode == exercise.mode && $0.mode != .bike }
    }

    /// Server list when a gym is active and the chip is on. No gym, or the chip off: the catalog.
    private var searchSource: [ExerciseSummary] {
        guard gymOnly, app.gymStore.active != nil else { return compatible }
        if let serverList {
            return serverList.filter { $0.mode == exercise.mode && $0.mode != .bike }
        }
        if filterFailed {
            return GymAvailability.ranked(compatible, equipment: app.gymStore.activeEquipment)
        }
        return compatible
    }

    private func row<Row: ExerciseRow>(_ candidate: Row, shared: Int?, lastUsedOn: CalendarDate?) -> some View {
        Button {
            pick(candidate)
            dismiss()
        } label: {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(candidate.displayName).typeRole(.body).foregroundStyle(Color.ink)
                Text(caption(candidate, shared: shared))
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
                if let lastUsedOn {
                    Text("Zuletzt: \(lastUsedOn.description)")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkTertiary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("swap-exercise-\(candidate.id)")
    }

    private func caption<Row: ExerciseRow>(_ candidate: Row, shared: Int?) -> String {
        var parts = [ExerciseCaption.text(candidate)]
        if let shared { parts.append(String(localized: "\(shared) gemeinsame Muskeln")) }

        let offlineRank = gymOnly && app.gymStore.active != nil && serverList == nil && filterFailed
        if offlineRank, !GymAvailability.isAvailable(candidate, equipment: app.gymStore.activeEquipment) {
            parts.append(String(localized: "Gerät nicht im Gym"))
        }

        return parts.joined(separator: " · ")
    }

    /// Same primary muscle and kind from the cached catalog; the domain ranking lives on the server.
    private var offlineExercises: [ExerciseSummary] {
        guard let current = app.exerciseCatalog.exercise(id: exercise.exerciseID) else { return [] }
        let primary = Set(current.muscles.elements.filter { $0.role == .primary }.map(\.muscle))

        return app.exerciseCatalog.attachable.filter { candidate in
            candidate.id != current.id
                && candidate.mode == current.mode
                && candidate.mode != .bike
                && !Set(candidate.muscles.elements.filter { $0.role == .primary }.map(\.muscle))
                .isDisjoint(with: primary)
        }
    }

    private func load() async {
        defer { loading = false }
        do {
            let list: ExerciseSuggestions = try await app.send(.similarExercises(id: exercise.exerciseID, gymActive: app.gymStore.filtersExercises))
            suggestions = list.suggestions
        } catch {
            offline = true
        }
    }
}
