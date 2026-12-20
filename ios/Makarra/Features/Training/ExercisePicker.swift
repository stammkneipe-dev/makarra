import SwiftUI

/// Search the catalog and pick one exercise, cardio under "Ausdauer" first. Shared by the live
/// workout and the editor.
struct ExercisePicker: View {
    let app: LoginState
    /// The studio allow/deny picker must see every exercise, so it turns the gym filter off.
    var respectsGym = true
    let pick: (ExerciseSummary) -> Void
    @State private var query = ""
    @State private var gymOnly = true
    @State private var serverList: [ExerciseSummary]?
    @State private var filterFailed = false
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
                }
            }
            .safeAreaInset(edge: .top, spacing: 0) {
                if respectsGym, app.gymStore.active != nil {
                    Toggle("Nur mein Gym", isOn: $gymOnly)
                        .typeRole(.subhead)
                        .padding(.horizontal, Theme.Space.edge)
                        .padding(.vertical, Theme.Space.row)
                        .background(Color.paper)
                        .accessibilityIdentifier("gym.filter")
                }
            }
            .task {
                await catalog.load(using: app)
                await app.gymStore.load(using: app)
                await reloadGymList()
            }
            .onChange(of: gymOnly) { _, _ in Task { await reloadGymList() } }
        }
    }

    private func reloadGymList() async {
        guard respectsGym, gymOnly, app.gymStore.active != nil else {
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

    /// Server list when a gym is active and the chip is on. Offline, the coarse rank still applies.
    /// No gym, or the chip off: the whole catalog, unfiltered.
    private var filtered: [ExerciseSummary] {
        let base: [ExerciseSummary]
        if respectsGym, gymOnly, app.gymStore.active != nil {
            if let serverList {
                base = serverList
            } else if filterFailed {
                base = GymAvailability.ranked(catalog.attachable, equipment: app.gymStore.activeEquipment)
            } else {
                base = catalog.attachable
            }
        } else {
            base = catalog.attachable
        }
        return ExerciseSearch.filter(base, query: query)
    }

    private var marksMissingEquipment: Bool {
        respectsGym && gymOnly && app.gymStore.active != nil && serverList == nil
    }

    /// The usual caption plus a marker when the offline rank put the row below; a server list is already filtered.
    private func caption<Row: ExerciseRow>(_ exercise: Row) -> String {
        let base = ExerciseCaption.text(exercise)
        guard marksMissingEquipment else { return base }
        let available = GymAvailability.isAvailable(exercise, equipment: app.gymStore.activeEquipment)
        return available ? base : base + " · " + String(localized: "Gerät nicht im Gym")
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
        case .loaded where filtered.isEmpty && !trimmedQuery.isEmpty:
            ContentUnavailableView {
                Label(String(localized: "Keine Übung gefunden"), systemImage: "magnifyingglass")
            } description: {
                Text(String(localized: "„\(trimmedQuery)“ ist nicht im Katalog."))
            } actions: {
                createButton.buttonStyle(.glass)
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
