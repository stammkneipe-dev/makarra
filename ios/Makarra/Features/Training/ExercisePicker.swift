import SwiftUI

/// Search the catalog and pick one exercise, cardio under "Ausdauer" first. Shared by the live
/// workout and the editor.
struct ExercisePicker: View {
    let app: LoginState
    let pick: (Exercise) -> Void
    @State private var query = ""
    @State private var howTo: ExerciseRef?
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
            }
            .sheet(item: $howTo) { ref in
                ExerciseDetailSheet(app: app, ref: ref)
            }
            .overlay { overlay }
            .searchable(text: $query, prompt: "Übung suchen")
            .navigationTitle("Übung hinzufügen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen", systemImage: "xmark", role: .cancel) { dismiss() }
                }
            }
            .task { await catalog.load(using: app) }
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
                        Text(MuscleGroupLabel.german(exercise.muscleGroup))
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            if exercise.imageCount > 0 || !exercise.instructionsDE.isEmpty {
                ExerciseInfoButton(exerciseID: exercise.id, name: exercise.displayName) { howTo = $0 }
            }
        }
    }

    private var catalog: ExerciseCatalogStore { app.exerciseCatalog }

    private var filtered: [Exercise] {
        ExerciseSearch.filter(catalog.attachable, query: query)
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
        case .loaded:
            EmptyView()
        }
    }
}

enum MuscleGroupLabel {
    static func german(_ group: String) -> String {
        switch group {
        case "chest": "Brust"
        case "back": "Rücken"
        case "shoulders": "Schultern"
        case "arms": "Arme"
        case "core": "Rumpf"
        case "legs": "Beine"
        case "cardio": "Ausdauer"
        default: group
        }
    }
}
