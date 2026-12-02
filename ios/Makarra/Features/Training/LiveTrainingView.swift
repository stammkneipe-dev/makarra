import SwiftUI

struct LiveTrainingView: View {
    let training: TrainingModel
    @State private var picking = false
    @State private var confirmingDiscard = false
    @State private var howTo: ExerciseRef?
    @FocusState private var focusedWeight: UUID?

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
                            SetRow(training: training, exerciseID: exercise.id, set: set, number: index + 1, focused: $focusedWeight)
                        }
                    } header: {
                        HStack {
                            Text(exercise.name)
                            Spacer()
                            ExerciseInfoButton(exerciseID: exercise.exerciseID, name: exercise.name) { howTo = $0 }
                        }
                    } footer: {
                        if let notes = exercise.notes {
                            Text(notes)
                        }
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle(draft.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("Fertig") { focusedWeight = nil }
                        .bold()
                }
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
                ExercisePicker(source: training) { training.addExercise($0) }
            }
            .sheet(item: $howTo) { ref in
                ExerciseDetailSheet(app: training.app, ref: ref)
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
    let focused: FocusState<UUID?>.Binding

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
            WeightField(training: training, exerciseID: exerciseID, set: set, focused: focused)
            Button {
                focused.wrappedValue = nil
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

}

/// The weight with its unit always visible. The text is the field's own state, so typing "62,"
/// is never rewritten mid-entry; every valid keystroke reaches the draft at once.
private struct WeightField: View {
    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    let focused: FocusState<UUID?>.Binding
    @State private var text = ""

    var body: some View {
        HStack(spacing: Theme.Space.unit) {
            TextField("0", text: $text)
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .monospacedDigit()
                .focused(focused, equals: set.id)
                .frame(minWidth: 40)
                .foregroundStyle(WeightInput.parse(text) == .invalid ? Color.danger : Color.ink)
                .accessibilityLabel("Gewicht in Kilogramm")
            Text("kg")
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
                .accessibilityHidden(true)
        }
        .frame(width: 76)
        .contentShape(Rectangle())
        .onTapGesture { focused.wrappedValue = set.id }
        .onAppear { text = WeightInput.text(for: set.weightKg) }
        .onChange(of: text) { _, new in
            switch WeightInput.parse(new) {
            case .empty: training.setWeight(nil, exerciseID: exerciseID, setID: set.id)
            case .value(let weight): training.setWeight(weight, exerciseID: exerciseID, setID: set.id)
            case .invalid: break
            }
        }
        .onChange(of: focused.wrappedValue == set.id) { _, isFocused in
            if !isFocused { text = WeightInput.text(for: set.weightKg) }
        }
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
