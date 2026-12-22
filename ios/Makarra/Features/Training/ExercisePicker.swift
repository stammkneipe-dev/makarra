import SwiftUI

/// Search the catalog and pick one exercise, cardio under "Ausdauer" first. Shared by the live
/// workout, the editor, the plan and the studio override picker. Compact filters live beside the
/// search field (#436); the shared active gym only re-ranks and hints, never hides rows (#363).
struct ExercisePicker: View {
    let app: LoginState
    /// The studio allow/deny picker must see every exercise, so it turns the gym switcher off.
    var respectsGym = true
    let pick: (ExerciseSummary) -> Void
    @State private var query = ""
    @State private var filter = ExerciseCatalogFilter()
    @State private var howTo: ExerciseRef?
    @State private var creating: NewOwnName?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                ForEach(ExerciseCatalog.groups(filtered), id: \.title) { group in
                    Section(group.title) {
                        ForEach(group.exercises) { exercise in
                            row(exercise)
                        }
                    }
                }
                if !trimmedQuery.isEmpty, !filtered.isEmpty {
                    Section { createButton }
                }
            }
            .sheet(item: $howTo) { ref in
                ExerciseDetailSheet(app: app, ref: ref)
            }
            .sheet(item: $creating) { new in
                OwnExerciseEditor(app: app, mode: .create(name: new.name)) { exercise in
                    pick(exercise)
                    dismiss()
                }
            }
            .overlay { overlay }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .tint(Color.kraftInk)
            .searchable(text: $query, prompt: "Übung suchen")
            .navigationTitle("Übung hinzufügen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                        .accessibilityIdentifier("sheet.cancel")
                }
            }
            .safeAreaInset(edge: .top, spacing: 0) {
                ExerciseFilterBar(app: app, filter: $filter, respectsGym: respectsGym)
            }
            .task {
                await catalog.load(using: app)
            }
            .task(id: respectsGym ? app.gymStore.preferenceKey : "static") {
                guard respectsGym else { return }
                await app.gymStore.load(using: app)
                await app.gymStore.refreshActiveExercises(using: app)
            }
        }
    }

    private func row(_ exercise: ExerciseSummary) -> some View {
        HStack {
            Button {
                pick(exercise)
                dismiss()
            } label: {
                HStack(spacing: Theme.Space.cardGap) {
                    if exercise.kind == .cardio {
                        Image(systemName: "figure.rower")
                            .foregroundStyle(Color.rad)
                            .accessibilityHidden(true)
                    }
                    VStack(alignment: .leading, spacing: Theme.Space.unit) {
                        Text(exercise.displayName)
                            .typeRole(.body)
                            .foregroundStyle(Color.ink)
                        Text(caption(exercise))
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("exercise-row-\(exercise.id)")
            .accessibilityValue(exercise.isOwn ? Text(String(localized: "Eigene Übung")) : Text(""))
            if exercise.hasHowTo {
                ExerciseInfoButton(exerciseID: exercise.id, name: exercise.displayName) { howTo = $0 }
            }
        }
    }

    private var catalog: ExerciseCatalogStore { app.exerciseCatalog }

    private var trimmedQuery: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }

    private var createButton: some View {
        Button {
            creating = NewOwnName(name: trimmedQuery)
        } label: {
            Label(String(localized: "„\(trimmedQuery)“ als eigene Übung anlegen"), systemImage: "plus.circle")
                .frame(minHeight: 44)
        }
    }

    /// The full catalog is always the source: the gym only changes order and hints (#363), and
    /// explicit filters plus the multilingual search narrow it (#436).
    private var filtered: [ExerciseSummary] {
        let source = respectsGym ? app.gymStore.ranked(catalog.attachable) : catalog.attachable
        return ExerciseSearch.filter(filter.filter(source), query: query)
    }

    /// The usual caption plus a marker when the active gym does not show the exercise; the gym
    /// name makes the location clear (#363). Rows the gym can do never carry the marker.
    private func caption(_ exercise: ExerciseSummary) -> String {
        let base = ExerciseCaption.text(exercise)
        guard respectsGym, let active = app.gymStore.active, !app.gymStore.isAvailable(exercise) else { return base }
        return base + " · " + String(localized: "Gerät nicht in \(active.name)")
    }

    @ViewBuilder
    private var overlay: some View {
        switch catalog.phase {
        case .loading:
            ProgressView()
        case .failed(let error):
            ContentUnavailableView {
                Label("Nicht geladen", systemImage: "wifi.exclamationmark")
            } description: {
                Text(error.userMessage)
            } actions: {
                Button("Erneut") { Task { await catalog.reload(using: app) } }
                    .buttonStyle(.glass)
            }
        case .loaded where filtered.isEmpty && (!trimmedQuery.isEmpty || filter.isActive):
            ContentUnavailableView {
                Label("Keine Übung gefunden", systemImage: "magnifyingglass")
            } description: {
                if filter.isActive {
                    Text("Keine Übung passt zu den Filtern.")
                } else {
                    Text(String(localized: "„\(trimmedQuery)“ ist nicht im Katalog."))
                }
            } actions: {
                if filter.isActive {
                    Button("Filter zurücksetzen") { filter.clear() }
                        .buttonStyle(.glass)
                }
                if !trimmedQuery.isEmpty {
                    createButton.buttonStyle(.glass)
                }
            }
        case .loaded:
            EmptyView()
        }
    }
}

/// The search text the editor starts from.
private struct NewOwnName: Identifiable {
    let name: String
    var id: String { name }
}

enum MuscleGroupLabel {
    static func german(_ group: String) -> String {
        switch group {
        case "chest": String(localized: "Brust")
        case "back": String(localized: "Rücken")
        case "shoulders": String(localized: "Schultern")
        case "arms": String(localized: "Arme")
        case "core": String(localized: "Rumpf")
        case "legs": String(localized: "Beine")
        case "cardio": String(localized: "Ausdauer")
        default: group
        }
    }
}