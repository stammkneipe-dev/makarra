import SwiftUI

/// The value of one set that the shared adjuster edits: a set row's reps or weight chip, tapped.
struct SetValueSelection: Hashable {
    enum Field: Hashable {
        case reps
        case weight
    }

    let exerciseID: UUID
    let setID: UUID
    let field: Field
}

/// The one adjuster of the live workout, docked above the floating bar: −, the value, +, and for
/// the weight the keyboard. The set rows stay one line; only this panel appears while a value is
/// being changed. Holding − or + keeps stepping.
struct SetAdjuster: View {
    let training: TrainingModel
    let draft: WorkoutDraft
    let selection: SetValueSelection
    let focused: FocusState<UUID?>.Binding
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if let exercise = draft.exercises.first(where: { $0.id == selection.exerciseID }),
           let set = exercise.sets.first(where: { $0.id == selection.setID }) {
            VStack(spacing: Theme.Space.unit) {
                HStack(spacing: Theme.Space.row) {
                    Text(caption(exercise: exercise, set: set))
                        .typeRole(.footnote)
                        .foregroundStyle(Color.inkSecondary)
                        .lineLimit(dynamicTypeSize.isAccessibilitySize ? 2 : 1)
                    Spacer(minLength: 0)
                    if draft.canCopyPrevious(exerciseID: exercise.id, setID: set.id) { copyPreviousButton }
                    if selection.field == .weight { keyboardButton }
                }
                HStack(spacing: Theme.Space.cardGap) {
                    stepButton(-1, set: set)
                    value(set)
                        .frame(maxWidth: .infinity)
                    stepButton(1, set: set)
                }
            }
            .padding(.horizontal, Theme.Space.cardPad)
            .padding(.vertical, Theme.Space.row)
            .glassEffect(.regular, in: .rect(cornerRadius: Theme.Radius.card))
            .sensoryFeedback(.selection, trigger: selection.field == .reps ? Double(set.reps) : set.weightKg)
            .accessibilityElement(children: .contain)
        }
    }

    /// "Bankdrücken · Satz 2": the row is out of the thumb's sight while the panel is open; the
    /// unit beside the value says which of its values this is.
    private func caption(exercise: WorkoutDraft.DraftExercise, set: WorkoutDraft.DraftSet) -> String {
        String(localized: "\(exercise.name) · \(exercise.label(of: set, letter: draft.letter(of: exercise)))")
    }

    @ViewBuilder
    private func value(_ set: WorkoutDraft.DraftSet) -> some View {
        switch selection.field {
        case .reps:
            HStack(alignment: .firstTextBaseline, spacing: Theme.Space.unit) {
                Text(verbatim: "\(set.reps)")
                    .typeRole(.metric)
                    .contentTransition(.numericText())
                    .foregroundStyle(Color.ink)
                Text("WH")
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
            }
            .lineLimit(1)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Wiederholungen")
            .accessibilityValue("\(set.reps) WH")
        case .weight:
            // The field's own text state belongs to one set; a new set starts it afresh.
            WeightField(training: training, exerciseID: selection.exerciseID, set: set, focused: focused, layout: .leading)
                .typeRole(.metric)
                .id(set.id)
        }
    }

    private func stepButton(_ sign: Int, set: WorkoutDraft.DraftSet) -> some View {
        Button {
            step(sign, set: set)
        } label: {
            Image(systemName: sign < 0 ? "minus" : "plus")
                .font(.title2.weight(.semibold))
                .frame(minWidth: 44, minHeight: 44)
        }
        .buttonStyle(.glass)
        .buttonBorderShape(.circle)
        .buttonRepeatBehavior(.enabled)
        .disabled(selection.field == .reps && !WorkoutDraft.DraftSet.repsRange.contains(set.reps + sign))
        .accessibilityLabel(stepLabel(sign))
    }

    private func stepLabel(_ sign: Int) -> String {
        let amount = WeightInput.text(for: WeightInput.step)
        switch (selection.field, sign < 0) {
        case (.reps, true): return String(localized: "1 Wiederholung weniger")
        case (.reps, false): return String(localized: "1 Wiederholung mehr")
        case (.weight, true): return String(localized: "\(amount) Kilogramm weniger")
        case (.weight, false): return String(localized: "\(amount) Kilogramm mehr")
        }
    }

    private func step(_ sign: Int, set: WorkoutDraft.DraftSet) {
        focused.wrappedValue = nil
        switch selection.field {
        case .reps: training.stepReps(by: sign, exerciseID: selection.exerciseID, setID: set.id)
        case .weight: training.stepWeight(by: Double(sign) * WeightInput.step, exerciseID: selection.exerciseID, setID: set.id)
        }
    }

    /// Titled where it fits; at accessibility sizes the arrow alone, VoiceOver still reads the title.
    private var copyPreviousButton: some View {
        Button {
            focused.wrappedValue = nil
            training.copyPrevious(exerciseID: selection.exerciseID, setID: selection.setID)
        } label: {
            if dynamicTypeSize.isAccessibilitySize {
                Label("Wie Satz davor", systemImage: "arrow.turn.down.right").labelStyle(.iconOnly)
            } else {
                Label("Wie Satz davor", systemImage: "arrow.turn.down.right").labelStyle(.titleAndIcon)
            }
        }
        .typeRole(.footnote)
        .buttonStyle(.borderless)
        .tint(Color.ink)
        .frame(minWidth: 44, minHeight: 44)
        .accessibilityHint("Wiederholungen und Gewicht vom Satz davor")
    }

    private var keyboardButton: some View {
        let typing = focused.wrappedValue == selection.setID
        return Button {
            focused.wrappedValue = typing ? nil : selection.setID
        } label: {
            Label(typing ? "Fertig" : "Tastatur", systemImage: typing ? "keyboard.chevron.compact.down" : "keyboard")
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .tint(Color.ink)
    }
}
