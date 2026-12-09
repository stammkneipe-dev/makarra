import SwiftUI

struct LiveTrainingView: View {
    @Bindable var training: TrainingModel
    @State private var picking = false
    @State private var ordering = false
    @State private var confirmingDiscard = false
    @State private var confirmingFinish = false
    @State private var howTo: ExerciseRef?
    @FocusState private var focusedWeight: UUID?

    var body: some View {
        if let draft = training.draft {
            List {
                if training.draftSaveFailed {
                    DraftSaveWarning { training.retryDraftSave() }
                }
                if draft.exercises.isEmpty {
                    EmptyWorkout { picking = true }
                        .listRowBackground(Color.surface)
                }
                ForEach(draft.exercises) { exercise in
                    let letter = draft.letter(of: exercise)
                    Section {
                        ForEach(Array(exercise.sets.enumerated()), id: \.element.id) { index, set in
                            if let seconds = set.hold {
                                TimeSetRow(training: training, exerciseID: exercise.id, set: set, seconds: seconds, label: exercise.label(of: set, letter: letter), focused: $focusedWeight)
                            } else if let interval = set.cardio {
                                CardioSetRow(training: training, exerciseID: exercise.id, set: set, interval: interval, number: index + 1)
                            } else {
                                SetRow(training: training, exerciseID: exercise.id, set: set, label: exercise.label(of: set, letter: letter), focused: $focusedWeight)
                            }
                        }
                    } header: {
                        HStack {
                            VStack(alignment: .leading, spacing: 0) {
                                SupersetTitle(name: exercise.name, letter: letter, partners: draft.partners(of: exercise).map(\.name))
                                MachineSettingsLine(app: training.app, exerciseID: exercise.exerciseID, name: exercise.name)
                            }
                            Spacer()
                            ExerciseInfoButton(exerciseID: exercise.exerciseID, name: exercise.name) { howTo = $0 }
                            ExerciseMenu(training: training, draft: draft, exercise: exercise)
                        }
                    } footer: {
                        if let notes = exercise.notes {
                            Text(notes)
                        }
                    }
                }
                if !draft.exercises.isEmpty {
                    FinishRow(training: training, draft: draft) { confirmingFinish = true }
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
                if draft.exercises.count > 1 {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Reihenfolge", systemImage: "arrow.up.arrow.down") { ordering = true }
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button { picking = true } label: {
                        Label("Übung hinzufügen", systemImage: "plus")
                    }
                }
            }
            .safeAreaBar(edge: .bottom) {
                BottomBar(training: training, draft: draft) { confirmingFinish = true }
            }
            .sheet(isPresented: $picking) {
                ExercisePicker(app: training.app) { training.addExercise($0) }
            }
            .sheet(isPresented: $ordering) {
                ExerciseOrderList(rows: orderRows(draft), disabled: false) { source, destination in
                    training.moveExercises(from: source, to: destination)
                } move: { row, move in
                    if let exercise = draft.exercises.first(where: { $0.id.uuidString == row.id }) {
                        training.move(exerciseID: exercise.id, move)
                    }
                }
            }
            .sheet(item: $howTo) { ref in
                ExerciseDetailSheet(app: training.app, ref: ref)
            }
            .confirmationDialog("Training verwerfen?", isPresented: $confirmingDiscard, titleVisibility: .visible) {
                Button("Verwerfen", role: .destructive) { Task { await training.discard() } }
            } message: {
                Text("Die erledigten Sätze werden nicht gespeichert.")
            }
            // An alert, not a sheet at the bottom: "Beenden" must not land where the thumb just tapped.
            .alert("Training beenden?", isPresented: $confirmingFinish) {
                Button("Weiter trainieren", role: .cancel) {}
                Button("Beenden") { Task { await training.finish() } }
                    .keyboardShortcut(.defaultAction)
            } message: {
                let open = draft.openSetCount
                if open > 0 {
                    Text("Noch \(open) Sätze offen. Offene Sätze werden nicht gespeichert.")
                } else {
                    Text("Alle Sätze erledigt.")
                }
            }
            .alert("Nicht gespeichert", item: $training.finishError) { _ in
                Button("OK", role: .cancel) {}
            } message: { error in
                Text("\(error.userMessage) Das Training bleibt erhalten, versuch es gleich noch einmal.")
            }
        }
    }
}

/// Non-blocking: the workout on screen is fine, only the crash copy on disk is stale (#134).
private struct DraftSaveWarning: View {
    let retry: () -> Void

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.cardGap) {
            Label("Training nicht auf dem Gerät gesichert. Bei einem Absturz gehen Änderungen verloren.", systemImage: "exclamationmark.triangle.fill")
                .typeRole(.footnote)
                .foregroundStyle(Color.danger)
            Spacer(minLength: 0)
            Button("Erneut versuchen", action: retry)
                .typeRole(.footnote)
        }
        .listRowBackground(Color.surface)
    }
}

extension LiveTrainingView {
    /// The rows of "Reihenfolge", read from the current draft on every change.
    private func orderRows(_ draft: WorkoutDraft) -> [ExerciseOrderList.Row] {
        draft.exercises.map { exercise in
            ExerciseOrderList.Row(
                id: exercise.id.uuidString, name: exercise.name, letter: draft.letter(of: exercise),
                moves: ExerciseOrder.Move.allCases.filter { draft.canMove(exercise, $0) }
            )
        }
    }
}

/// A workout without exercises, as after "Ohne Plan starten": the add action in the list itself,
/// so the first exercise does not depend on finding the toolbar's plus.
private struct EmptyWorkout: View {
    let add: () -> Void

    var body: some View {
        ContentUnavailableView {
            Label("Noch keine Übung", systemImage: AppTab.kraft.symbol)
        } description: {
            Text("Wähle die erste Übung, dann trägst du hier deine Sätze ein.")
        } actions: {
            Button("Übung hinzufügen", systemImage: "plus", action: add)
                // Same as TrackerEmptyState: a list row would give the Label an icon column.
                .labelStyle(.titleAndIcon)
                .buttonSizing(.fitted)
                .buttonStyle(.glassProminent)
                .tint(Color.kraftFill)
        }
    }
}

/// "Training beenden" after the last exercise, in the list rather than floating, so it is reached
/// on purpose (issue #227). It asks first, like the floating button does.
private struct FinishRow: View {
    let training: TrainingModel
    let draft: WorkoutDraft
    let confirm: () -> Void

    var body: some View {
        Section {
            Button(action: confirm) {
                Text("Training beenden · \(draft.doneWorkSetCount) Sätze")
                    .frame(maxWidth: .infinity)
            }
            .disabled(!draft.canFinish || training.finishing)
            .listRowBackground(Color.surface)
        }
    }
}

/// The floating controls above the sets: the countdown with its skip button, then one button
/// that does what `WorkoutDraft.floatingAction` says. Glass, because it is the control layer;
/// the set rows below stay paper.
private struct BottomBar: View {
    let training: TrainingModel
    let draft: WorkoutDraft
    let confirmFinish: () -> Void

    var body: some View {
        let action = draft.floatingAction
        GlassEffectContainer(spacing: Theme.Space.cardGap) {
            VStack(spacing: Theme.Space.cardGap) {
                if let running = draft.stopwatch {
                    StopwatchBar(running: running, name: draft.exercises.first { $0.id == running.exerciseID }?.name ?? draft.title)
                } else if let endsAt = draft.rest.endsAt, endsAt > Date() {
                    RestBar(endsAt: endsAt, total: draft.rest.total, interval: draft.rest.isInterval) {
                        Task { await training.skipRest() }
                    }
                }
                Button {
                    if action == .finish {
                        confirmFinish()
                    } else {
                        Task { await training.perform(action) }
                    }
                } label: {
                    Group {
                        if training.finishing {
                            ProgressView()
                        } else {
                            FloatingLabel(action: action, doneWorkSets: draft.doneWorkSetCount)
                        }
                    }
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(.glassProminent)
                .controlSize(.large)
                .tint(Color.kraftFill)
                .disabled(action == .none || training.finishing)
                .accessibilityLabel(accessibilityLabel(action))
            }
            .padding(.horizontal, Theme.Space.edge)
            .padding(.bottom, Theme.Space.row)
        }
        // Beyond this the bar would cover most of the sets it floats over.
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
    }

    private func accessibilityLabel(_ action: FloatingAction) -> String {
        switch action {
        case .completeNext(_, let label): String(localized: "\(label) erledigen")
        case .startStopwatch(_, let label): String(localized: "\(label) starten")
        case .stopStopwatch: String(localized: "Stoppuhr stoppen")
        case .finish, .none: String(localized: "Training beenden · \(draft.doneWorkSetCount) Sätze")
        }
    }
}

/// The button's title, with the set it acts on underneath.
private struct FloatingLabel: View {
    let action: FloatingAction
    let doneWorkSets: Int

    var body: some View {
        switch action {
        case .completeNext(_, let label):
            titled("Satz erledigt", label)
        case .startStopwatch(_, let label):
            titled("Start", label)
        case .stopStopwatch:
            Text("Stopp").lineLimit(1)
        case .finish, .none:
            Text("Training beenden · \(doneWorkSets) Sätze").lineLimit(1)
        }
    }

    private func titled(_ title: LocalizedStringKey, _ label: String) -> some View {
        VStack(spacing: 0) {
            Text(title).lineLimit(1)
            Text(label)
                .typeRole(.footnote)
                .lineLimit(1)
                .opacity(0.85)
        }
    }
}

/// The running stopwatch above the floating button, which shows "Stopp": the time counting up
/// and the target.
private struct StopwatchBar: View {
    let running: WorkoutDraft.Stopwatch
    let name: String

    var body: some View {
        HStack(spacing: Theme.Space.cardGap) {
            VStack(alignment: .leading, spacing: 0) {
                Text(running.startedAt, style: .timer)
                    .typeRole(.display)
                    .monospacedDigit()
                    .lineLimit(1)
                    .foregroundStyle(Color.ink)
                Text(running.targetS.map { String(localized: "\(name) · Ziel \(HoldFormat.duration($0))") } ?? name)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                    .lineLimit(1)
            }
            .padding(.horizontal, Theme.Space.cardPad)
            .padding(.vertical, Theme.Space.row)
            .frame(maxWidth: .infinity, alignment: .leading)
            .glassEffect(.regular, in: .capsule)
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Stoppuhr")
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
