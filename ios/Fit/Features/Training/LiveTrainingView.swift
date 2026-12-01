import SwiftUI

struct LiveTrainingView: View {
    let training: TrainingModel
    @State private var picking = false
    @State private var confirmingDiscard = false

    var body: some View {
        if let draft = training.draft {
            List {
                if draft.exercises.isEmpty {
                    Text("Füge oben rechts eine Übung hinzu.")
                        .typeRole(.subhead)
                        .foregroundStyle(Color.inkSecondary)
                        .listRowBackground(Color.surface)
                }
                ForEach(draft.exercises) { exercise in
                    Section {
                        ForEach(Array(exercise.sets.enumerated()), id: \.element.id) { index, set in
                            SetRow(training: training, exerciseID: exercise.id, set: set, number: index + 1)
                        }
                    } header: {
                        Text(exercise.name)
                    } footer: {
                        if let notes = exercise.notes {
                            Text(notes)
                        }
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .navigationTitle(draft.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("Verwerfen", role: .destructive) { confirmingDiscard = true }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button { picking = true } label: {
                        Label("Übung hinzufügen", systemImage: "plus")
                    }
                }
            }
            .safeAreaInset(edge: .bottom) {
                BottomBar(training: training, draft: draft)
            }
            .task(id: draft.rest.endsAt) {
                guard let end = draft.rest.endsAt else { return }
                let delay = end.timeIntervalSinceNow
                if delay > 0 {
                    try? await Task.sleep(for: .seconds(delay))
                }
                guard !Task.isCancelled else { return }
                training.restElapsed(endingAt: end)
            }
            .sensoryFeedback(.warning, trigger: training.restElapsedCount)
            .sheet(isPresented: $picking) {
                ExercisePicker(training: training)
            }
            .confirmationDialog("Training verwerfen?", isPresented: $confirmingDiscard, titleVisibility: .visible) {
                Button("Verwerfen", role: .destructive) { Task { await training.discard() } }
            } message: {
                Text("Die erledigten Sätze werden nicht gespeichert.")
            }
            .alert("Nicht gespeichert", isPresented: finishErrorShown, presenting: training.finishError) { _ in
                Button("OK", role: .cancel) {}
            } message: { error in
                Text(error.userMessage + " Das Training bleibt erhalten, versuch es gleich noch einmal.")
            }
        }
    }

    private var finishErrorShown: Binding<Bool> {
        Binding(get: { training.finishError != nil }, set: { if !$0 { training.finishError = nil } })
    }
}

private struct SetRow: View {
    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    let number: Int

    var body: some View {
        HStack(spacing: Theme.Space.cardGap) {
            Text("Satz \(number)")
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
            Stepper(value: reps, in: 1...100) {
                Text("\(set.reps) WH")
                    .typeRole(.body)
                    .monospacedDigit()
            }
            TextField("kg", value: weight, format: .number)
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .monospacedDigit()
                .frame(width: 56)
            Button {
                Task { await training.toggleSet(exerciseID: exerciseID, setID: set.id) }
            } label: {
                Image(systemName: set.done ? "checkmark.circle.fill" : "checkmark.circle")
                    .font(.title2)
                    .foregroundStyle(set.done ? Color.kraft : Color.inkTertiary)
                    .frame(minWidth: 44, minHeight: 44)
            }
            .buttonStyle(.borderless)
            .accessibilityLabel(set.done ? "Satz \(number) erledigt" : "Satz \(number) erledigen")
        }
        .listRowBackground(set.done ? Color.kraftSoft : Color.surface)
        .sensoryFeedback(.success, trigger: set.done) { _, done in done }
    }

    private var reps: Binding<Int> {
        Binding(get: { set.reps }, set: { training.setReps($0, exerciseID: exerciseID, setID: set.id) })
    }

    private var weight: Binding<Double?> {
        Binding(get: { set.weightKg }, set: { training.setWeight($0, exerciseID: exerciseID, setID: set.id) })
    }
}

private struct BottomBar: View {
    let training: TrainingModel
    let draft: WorkoutDraft

    var body: some View {
        VStack(spacing: Theme.Space.cardGap) {
            if case .running(let endsAt, let total) = draft.rest.state, endsAt > Date() {
                RestBar(endsAt: endsAt, total: total) {
                    Task { await training.skipRest() }
                }
            }
            Button {
                Task { await training.finish() }
            } label: {
                Group {
                    if training.finishing {
                        ProgressView()
                    } else {
                        Text("Training beenden · \(draft.doneSetCount) Sätze")
                    }
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .tint(Color.kraft)
            .disabled(draft.doneSetCount == 0 || training.finishing)
        }
        .padding(Theme.Space.edge)
        .background(Color.surface)
        .overlay(alignment: .top) {
            Rectangle()
                .fill(Color.hairline)
                .frame(height: Theme.Size.cardStroke)
        }
    }
}

private struct RestBar: View {
    let endsAt: Date
    let total: TimeInterval
    let skip: () -> Void

    var body: some View {
        let start = endsAt.addingTimeInterval(-total)
        HStack(spacing: Theme.Space.cardGap) {
            Text(timerInterval: start...endsAt, countsDown: true)
                .typeRole(.display)
                .monospacedDigit()
                .foregroundStyle(Color.ink)
            ProgressView(timerInterval: start...endsAt, countsDown: true) {
                EmptyView()
            } currentValueLabel: {
                EmptyView()
            }
            .tint(Color.kraft)
            Button("Überspringen", action: skip)
                .buttonStyle(.bordered)
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Pause")
    }
}

private struct ExercisePicker: View {
    let training: TrainingModel
    @State private var query = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List(filtered) { exercise in
                Button {
                    training.addExercise(exercise)
                    dismiss()
                } label: {
                    VStack(alignment: .leading, spacing: Theme.Space.unit) {
                        Text(exercise.name)
                            .typeRole(.body)
                            .foregroundStyle(Color.ink)
                        Text(MuscleGroupLabel.german(exercise.muscleGroup))
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                    }
                }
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
        query.isEmpty ? training.catalog : training.catalog.filter { $0.name.localizedCaseInsensitiveContains(query) }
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
