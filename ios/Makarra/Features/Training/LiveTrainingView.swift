import SwiftUI

struct LiveTrainingView: View {
    @Bindable var training: TrainingModel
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
                            if let interval = set.cardio {
                                CardioSetRow(training: training, exerciseID: exercise.id, set: set, interval: interval, number: index + 1)
                            } else {
                                SetRow(training: training, exerciseID: exercise.id, set: set, number: index + 1, focused: $focusedWeight)
                            }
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
            .safeAreaBar(edge: .bottom) {
                BottomBar(training: training, draft: draft)
            }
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
            .alert("Nicht gespeichert", item: $training.finishError) { _ in
                Button("OK", role: .cancel) {}
            } message: { error in
                Text("\(error.userMessage) Das Training bleibt erhalten, versuch es gleich noch einmal.")
            }
        }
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

/// The floating controls above the sets: the countdown with its skip button, then "Training
/// beenden". Glass, because it is the control layer; the set rows below stay paper.
private struct BottomBar: View {
    let training: TrainingModel
    let draft: WorkoutDraft

    var body: some View {
        GlassEffectContainer(spacing: Theme.Space.cardGap) {
            VStack(spacing: Theme.Space.cardGap) {
                if let endsAt = draft.rest.endsAt, endsAt > Date() {
                    RestBar(endsAt: endsAt, total: draft.rest.total, interval: draft.rest.isInterval) {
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
                .buttonStyle(.glassProminent)
                .controlSize(.large)
                .tint(Color.kraftFill)
                .disabled(draft.doneSetCount == 0 || training.finishing)
            }
            .padding(.horizontal, Theme.Space.edge)
            .padding(.bottom, Theme.Space.row)
        }
        // Beyond this the bar would cover most of the sets it floats over.
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
    }
}

private struct RestBar: View {
    let endsAt: Date
    let total: TimeInterval
    /// A cardio interval counts down here like a rest, in the Ausdauer color.
    let interval: Bool
    let skip: () -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Group {
            // At accessibility sizes the countdown and the skip button need a row each, or the
            // countdown breaks after its colon and the button label mid-word.
            if dynamicTypeSize.isAccessibilitySize {
                VStack(spacing: Theme.Space.cardGap) {
                    countdown
                    skipButton.frame(maxWidth: .infinity)
                }
            } else {
                HStack(spacing: Theme.Space.cardGap) {
                    countdown
                    skipButton
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(interval ? "Ausdauer" : "Pause")
    }

    private var countdown: some View {
        let start = endsAt.addingTimeInterval(-total)
        return HStack(spacing: Theme.Space.cardGap) {
            Text(timerInterval: start...endsAt, countsDown: true)
                .typeRole(.display)
                .monospacedDigit()
                .lineLimit(1)
                // The progress bar is greedy; without this the countdown shrinks to "1:…".
                .fixedSize()
                .foregroundStyle(Color.ink)
            ProgressView(timerInterval: start...endsAt, countsDown: true) {
                EmptyView()
            } currentValueLabel: {
                EmptyView()
            }
            .tint(interval ? Color.rad : Color.kraft)
        }
        .padding(.horizontal, Theme.Space.cardPad)
        .padding(.vertical, Theme.Space.row)
        .glassEffect(.regular, in: .capsule)
    }

    private var skipButton: some View {
        Button(action: skip) {
            Text(interval ? "Beenden" : "Überspringen")
                .lineLimit(1)
                .minimumScaleFactor(0.7)
        }
        .buttonStyle(.glass)
        .controlSize(.large)
    }
}
