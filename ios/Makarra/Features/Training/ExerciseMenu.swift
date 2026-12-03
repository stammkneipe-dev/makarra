import SwiftUI

/// The "…" menu in a strength exercise's header during the live workout.
struct ExerciseMenu: View {
    let training: TrainingModel
    let draft: WorkoutDraft
    let exercise: WorkoutDraft.DraftExercise
    @State private var editingRest = false

    private var grouped: Bool { draft.letter(of: exercise) != nil }

    /// "Supersatz auflösen" in a group, else "Mit nächster Übung verbinden" when allowed (ADR-012).
    @ViewBuilder private var supersetButton: some View {
        if grouped {
            Button("Supersatz auflösen", systemImage: "link.badge.minus") { training.unlink(exerciseID: exercise.id) }
        } else if draft.canLink(exercise) {
            Button("Mit nächster Übung verbinden", systemImage: "link") { training.linkWithNext(exerciseID: exercise.id) }
        }
    }

    private var canSuggest: Bool { !WarmupRamp.sets(workingKg: draft.workingWeight(of: exercise)).isEmpty }

    var body: some View {
        Menu {
            Section {
                Button("Aufwärmen vorschlagen", systemImage: "flame") {
                    training.suggestWarmups(exerciseID: exercise.id)
                }
                .disabled(!canSuggest)
            } footer: {
                if !canSuggest { Text("Erst Arbeitsgewicht über 20 kg eintragen") }
            }
            Button("Aufwärmsatz hinzufügen", systemImage: "plus") {
                training.addWarmupSet(exerciseID: exercise.id)
            }
            Button("Pause ändern", systemImage: "timer") { editingRest = true }
            Section { supersetButton }
        } label: {
            Label("Optionen für \(exercise.name)", systemImage: "ellipsis.circle")
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
        }
        .buttonStyle(.borderless)
        .tint(Color.inkSecondary)
        .accessibilityActions {
            if canSuggest {
                Button("Aufwärmen vorschlagen") { training.suggestWarmups(exerciseID: exercise.id) }
            }
            Button("Aufwärmsatz hinzufügen") { training.addWarmupSet(exerciseID: exercise.id) }
            Button("Pause ändern") { editingRest = true }
            supersetButton
        }
        .sheet(isPresented: $editingRest) {
            RestEditor(name: exercise.name, initial: draft.restSeconds(of: exercise)) { seconds in
                training.setRest(seconds, exerciseID: exercise.id)
            }
            .presentationDetents([.medium])
        }
    }
}
