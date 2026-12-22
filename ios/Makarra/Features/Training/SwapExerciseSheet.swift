import SwiftUI

/// "Übung tauschen" in the live workout (issue #276): the API's ranked suggestions, the cached
/// catalog filtered by primary muscle when offline, and the whole compatible catalog while
/// searching. The shared gym switcher and compact filters (#363, #436) stay beside the search
/// field; changing gym refreshes suggestions and ranking without dropping query, filters or sets.
struct SwapExerciseSheet: View {
    let app: LoginState
    let exercise: WorkoutDraft.DraftExercise
    let pick: (any ExerciseRow) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var suggestions: [ExerciseSuggestion] = []
    @State private var offline = false
    @State private var loading = true
    @State private var query = ""
    @State private var filter = ExerciseCatalogFilter()
    @State private var suggestionRequest = 0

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
                        .accessibilityIdentifier("sheet.cancel")
                }
            }
            .safeAreaInset(edge: .top, spacing: 0) {
                ExerciseFilterBar(app: app, filter: $filter)
            }
            .task {
                await app.exerciseCatalog.load(using: app)
            }
            .task(id: app.gymStore.preferenceKey) {
                await app.gymStore.load(using: app)
                await app.gymStore.refreshActiveExercises(using: app)
                await loadSuggestions()
            }
        }
    }

    private var trimmedQuery: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

    @ViewBuilder private var suggestionsSection: some View {
        if loading && suggestions.isEmpty {
            Section { ProgressView() }
        } else if offline {
            if offlineCandidates.isEmpty {
                emptySection(similar: true)
            } else {
                Section {
                    ForEach(offlineCandidates) { candidate in
                        row(candidate, shared: nil, lastUsedOn: nil)
                    }
                } header: {
                    Text("Ähnliche Übungen")
                } footer: {
                    Text("Offline: Übungen mit demselben Hauptmuskel aus dem gespeicherten Katalog.")
                }
            }
        } else if displayedSuggestions.isEmpty {
            emptySection(similar: true)
        } else {
            Section("Ähnliche Übungen") {
                ForEach(displayedSuggestions) { suggestion in
                    row(suggestion.exercise, shared: suggestion.sharedSecondary, lastUsedOn: suggestion.lastUsedOn)
                }
            }
        }
    }

    @ViewBuilder private var searchSection: some View {
        if searchResults.isEmpty {
            emptySection(similar: false)
        } else {
            Section("Katalog") {
                ForEach(searchResults) { candidate in
                    row(candidate, shared: nil, lastUsedOn: nil)
                }
            }
        }
    }

    private func emptySection(similar: Bool) -> some View {
        Section {
            ContentUnavailableView {
                Label(similar ? "Keine ähnliche Übung" : "Keine Übung gefunden", systemImage: "magnifyingglass")
            } description: {
                if filter.isActive {
                    Text("Keine Übung passt zu den Filtern.")
                } else if similar {
                    Text("Such eine Übung im ganzen Katalog.")
                } else {
                    Text(String(localized: "„\(trimmedQuery)“ ist nicht im Katalog."))
                }
            } actions: {
                if filter.isActive {
                    Button("Filter zurücksetzen") { filter.clear() }
                }
            }
        }
    }

    /// Only what a swap can take: not bike, same set mode as the live entry (issue #276).
    private var compatible: [ExerciseSummary] {
        app.exerciseCatalog.attachable.filter { $0.mode == exercise.mode && $0.mode != .bike }
    }

    /// Search over the whole compatible catalog, ranked by the active gym and narrowed by the
    /// explicit filters; the gym never removes a row from the source list.
    private var searchResults: [ExerciseSummary] {
        let source = filter.filter(app.gymStore.ranked(compatible))
        return ExerciseSearch.filter(source, query: query)
    }

    /// Suggestions stay in server rank order within the available/unavailable groups, but the
    /// local gym state re-partitions immediately on a switch while the /similar refresh runs.
    private var displayedSuggestions: [ExerciseSuggestion] {
        let compatibleSuggestions = suggestions.filter {
            $0.exercise.mode == exercise.mode && $0.exercise.mode != .bike && matchesFilter($0)
        }
        guard app.gymStore.active != nil else { return compatibleSuggestions }
        return compatibleSuggestions.filter { app.gymStore.isAvailable($0.exercise) }
            + compatibleSuggestions.filter { !app.gymStore.isAvailable($0.exercise) }
    }

    private func matchesFilter(_ suggestion: ExerciseSuggestion) -> Bool {
        filter.matches(
            muscleGroup: suggestion.exercise.muscleGroup,
            equipment: suggestion.exercise.equipment,
            equipmentFree: app.exerciseCatalog.exercise(id: suggestion.id)?.equipmentFree
        )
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
        if let active = app.gymStore.active, !app.gymStore.isAvailable(candidate) {
            parts.append(String(localized: "Gerät nicht in \(active.name)"))
        }
        return parts.joined(separator: " · ")
    }

    /// Same primary muscle and kind from the cached catalog; the domain ranking lives on the server.
    private var offlineCandidates: [ExerciseSummary] {
        guard let current = app.exerciseCatalog.exercise(id: exercise.exerciseID) else { return [] }
        let primary = Set(current.muscles.elements.filter { $0.role == .primary }.map(\.muscle))
        let matches = app.exerciseCatalog.attachable.filter { candidate in
            candidate.id != current.id
                && candidate.mode == current.mode
                && candidate.mode != .bike
                && !Set(candidate.muscles.elements.filter { $0.role == .primary }.map(\.muscle))
                .isDisjoint(with: primary)
        }
        return filter.filter(app.gymStore.ranked(matches))
    }

    /// Refreshes on every gym preference change. The request token and elapsed cancellation keep
    /// a slow older answer from replacing a newer one; failure falls back to the cached list.
    private func loadSuggestions() async {
        suggestionRequest += 1
        let request = suggestionRequest
        if suggestions.isEmpty { loading = true }
        do {
            let list: ExerciseSuggestions = try await app.send(.similarExercises(id: exercise.exerciseID, gymActive: app.gymStore.filtersExercises))
            guard request == suggestionRequest, !Task.isCancelled else { return }
            suggestions = list.suggestions
            offline = false
        } catch {
            guard request == suggestionRequest, !Task.isCancelled else { return }
            if case .transport(.cancelled) = error { return }
            offline = true
        }
        if request == suggestionRequest { loading = false }
    }
}