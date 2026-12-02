import SwiftUI

/// A model that loads the strength catalog for `ExercisePicker`. The picker reads `catalog` in its
/// body, so an observable source refreshes the list once the catalog arrives.
@MainActor
protocol ExerciseCatalogSource: AnyObject {
    var app: LoginState { get }
    var catalog: [Exercise] { get }
    func loadCatalog() async
}

extension TrainingModel: ExerciseCatalogSource {}

extension WorkoutEditor: ExerciseCatalogSource {}

/// Search the strength catalog and pick one exercise. Shared by the live workout and the editor.
struct ExercisePicker: View {
    let source: any ExerciseCatalogSource
    let pick: (Exercise) -> Void
    @State private var query = ""
    @State private var howTo: ExerciseRef?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List(filtered) { exercise in
                HStack {
                    Button {
                        pick(exercise)
                        dismiss()
                    } label: {
                        VStack(alignment: .leading, spacing: Theme.Space.unit) {
                            Text(exercise.displayName)
                                .typeRole(.body)
                                .foregroundStyle(Color.ink)
                            Text(MuscleGroupLabel.german(exercise.muscleGroup))
                                .typeRole(.caption)
                                .foregroundStyle(Color.inkTertiary)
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
            .sheet(item: $howTo) { ref in
                ExerciseDetailSheet(app: source.app, ref: ref)
            }
            .overlay {
                if source.catalog.isEmpty {
                    ProgressView()
                }
            }
            .searchable(text: $query, prompt: "Übung suchen")
            .navigationTitle("Übung hinzufügen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen") { dismiss() }
                }
            }
            .task { await source.loadCatalog() }
        }
    }

    private var filtered: [Exercise] {
        ExerciseSearch.filter(source.catalog, query: query)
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
