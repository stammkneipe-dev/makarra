import SwiftUI

/// The "…" menu in an exercise's header during the live workout; a cardio exercise only moves.
struct ExerciseMenu: View {
    let training: TrainingModel
    let draft: WorkoutDraft
    let exercise: WorkoutDraft.DraftExercise
    @State private var editingRest = false
    @State private var editingSettings = false
    @State private var swapping = false

    /// With settings stored, the line under the name opens the editor instead (#94).
    private var offersSettings: Bool { training.app.machineSettings.settings(for: exercise.exerciseID).isEmpty }

    private var grouped: Bool { draft.letter(of: exercise) != nil }

    /// "Supersatz auflösen" in a group, else "Mit nächster Übung verbinden" when allowed (ADR-012).
    @ViewBuilder private var supersetButton: some View {
        if grouped {
            Button("Supersatz auflösen", systemImage: "link.badge.minus") { training.unlink(exerciseID: exercise.id) }
        } else if draft.canLink(exercise) {
            Button("Mit nächster Übung verbinden", systemImage: "link") { training.linkWithNext(exerciseID: exercise.id) }
        }
    }

    private var moves: [ExerciseOrder.Move] { ExerciseOrder.Move.allCases.filter { draft.canMove(exercise, $0) } }

    private var canSuggest: Bool { !WarmupRamp.sets(workingKg: draft.workingWeight(of: exercise)).isEmpty }

    /// Nothing left to swap once every set is done (issue #276).
    private var canSwap: Bool { exercise.sets.contains { !$0.done } }

    var body: some View {
        if exercise.isCardio {
            moveMenu
        } else {
            strengthMenu
        }
    }

    /// A cardio exercise only moves (issue #92); `moves` is empty with a single exercise.
    @ViewBuilder private var moveMenu: some View {
        if !moves.isEmpty {
            Menu {
                ExerciseMoveButtons(moves: moves) { training.move(exerciseID: exercise.id, $0) }
            } label: {
                menuLabel
            }
            .buttonStyle(.borderless)
            .tint(Color.inkSecondary)
            .accessibilityActions {
                ForEach(moves, id: \.self) { move in
                    Button(move.title) { training.move(exerciseID: exercise.id, move) }
                }
            }
        }
    }

    private var menuLabel: some View {
        Label("Optionen für \(exercise.name)", systemImage: "ellipsis.circle")
            .labelStyle(.iconOnly)
            .frame(minWidth: 44, minHeight: 44)
    }

    private var strengthMenu: some View {
        Menu {
            Section {
                Button("Aufwärmen vorschlagen", systemImage: "flame") {
                    training.suggestWarmups(exerciseID: exercise.id)
                }
                .disabled(!canSuggest)
            } footer: {
                if !canSuggest { Text("Erst Arbeitsgewicht über 20 kg eintragen") }
            }
            Button("Satz hinzufügen", systemImage: "plus.square") {
                training.addWorkSet(exerciseID: exercise.id)
            }
            .disabled(!draft.canAddWorkSet(exerciseID: exercise.id))
            Button("Aufwärmsatz hinzufügen", systemImage: "plus") {
                training.addWarmupSet(exerciseID: exercise.id)
            }
            .disabled(!draft.canAddWarmupSet(exerciseID: exercise.id))
            Button("Pause ändern", systemImage: "timer") { editingRest = true }
            if canSwap {
                Button("Übung tauschen", systemImage: "arrow.triangle.2.circlepath") { swapping = true }
            }
            if offersSettings {
                Button("Einstellungen merken", systemImage: "slider.horizontal.3") { editingSettings = true }
            }
            Section { supersetButton }
            Section { ExerciseMoveButtons(moves: moves) { training.move(exerciseID: exercise.id, $0) } }
        } label: {
            menuLabel
        }
        .buttonStyle(.borderless)
        .tint(Color.inkSecondary)
        .accessibilityActions {
            if canSuggest {
                Button("Aufwärmen vorschlagen") { training.suggestWarmups(exerciseID: exercise.id) }
            }
            if draft.canAddWorkSet(exerciseID: exercise.id) {
                Button("Satz hinzufügen") { training.addWorkSet(exerciseID: exercise.id) }
            }
            if draft.canAddWarmupSet(exerciseID: exercise.id) {
                Button("Aufwärmsatz hinzufügen") { training.addWarmupSet(exerciseID: exercise.id) }
            }
            Button("Pause ändern") { editingRest = true }
            if canSwap {
                Button("Übung tauschen") { swapping = true }
            }
            if offersSettings {
                Button("Einstellungen merken") { editingSettings = true }
            }
            supersetButton
            ForEach(moves, id: \.self) { move in
                Button(move.title) { training.move(exerciseID: exercise.id, move) }
            }
        }
        .sheet(isPresented: $editingRest) {
            RestEditor(name: exercise.name, initial: draft.restSeconds(of: exercise)) { seconds in
                training.setRest(seconds, exerciseID: exercise.id)
            }
            .presentationDetents([.medium])
        }
        .sheet(isPresented: $editingSettings) {
            MachineSettingsEditor(app: training.app, exerciseID: exercise.exerciseID, name: exercise.name)
        }
        .sheet(isPresented: $swapping) {
            SwapExerciseSheet(app: training.app, exercise: exercise) { candidate in
                training.swapExercise(exerciseID: exercise.id, to: candidate)
            }
        }
    }
}
