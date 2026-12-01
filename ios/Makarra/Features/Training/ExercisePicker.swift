import SwiftUI

struct ExercisePicker: View {
    let training: TrainingModel
    @State private var query = ""
    @State private var howTo: ExerciseRef?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List(filtered) { exercise in
                HStack {
                    Button {
                        training.addExercise(exercise)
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
                ExerciseDetailSheet(app: training.app, ref: ref)
            }
            .overlay {
                if training.catalog.isEmpty {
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
            .task { await training.loadCatalog() }
        }
    }

    private var filtered: [Exercise] {
        // German and English names both match, so "bench" still finds Bankdrücken.
        query.isEmpty ? training.catalog : training.catalog.filter {
            $0.displayName.localizedStandardContains(query) || $0.name.localizedStandardContains(query)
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
