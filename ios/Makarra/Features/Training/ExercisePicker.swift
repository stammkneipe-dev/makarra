import SwiftUI

/// Search the catalog and pick one exercise, cardio under "Ausdauer" first. Shared by the live
/// workout and the editor.
struct ExercisePicker: View {
    let app: LoginState
    let pick: (Exercise) -> Void
    @State private var query = ""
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
            .task {
                await catalog.load(using: app)
                await app.gymStore.load(using: app)
            }
        }
    }

    private func row(_ exercise: Exercise) -> some View {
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
            if exercise.imageCount > 0 || !exercise.instructionsDE.isEmpty || exercise.notes != nil {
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

    private var filtered: [Exercise] {
        GymAvailability.ranked(
            ExerciseSearch.filter(catalog.attachable, query: query),
            equipment: app.gymStore.activeEquipment
        )
    }

    /// The usual caption plus a marker when the active gym lacks the equipment; the row stays.
    private func caption(_ exercise: Exercise) -> String {
        let base = ExerciseCaption.text(exercise)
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
