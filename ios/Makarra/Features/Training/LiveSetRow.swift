import SwiftUI

/// A strength set in the live workout: label, reps, weight, and the check that starts its rest.
/// Swipe or long-press switches it between warm-up and work set (ADR-009).
struct SetRow: View {
    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    /// "Aufwärmen 1" or "Satz 1", from `DraftExercise.label(of:)`.
    let label: String
    let focused: FocusState<UUID?>.Binding
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    /// The work set before this one, when "Wie Satz davor" would change something.
    private var previous: WorkoutDraft.DraftSet? {
        guard !set.done, let previous = training.draft?.previousWorkSet(exerciseID: exerciseID, setID: set.id),
              previous.reps != set.reps || previous.weightKg != set.weightKg
        else { return nil }
        return previous
    }

    var body: some View {
        Group {
            // At accessibility sizes each control gets its own line (#141); side by side the reps
            // break per letter and the weight field clips to its unit.
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: Theme.Space.row) {
                    HStack {
                        setLabel
                        Spacer(minLength: Theme.Space.row)
                        checkButton
                    }
                    repsStepper(stacked: true)
                    WeightField(training: training, exerciseID: exerciseID, set: set, focused: focused)
                        .frame(maxWidth: .infinity, alignment: .trailing)
                    HStack {
                        StepButton(delta: -WeightInput.step) { step($0) }
                        Spacer(minLength: Theme.Space.row)
                        StepButton(delta: WeightInput.step) { step($0) }
                    }
                    if previous != nil { copyPreviousButton }
                }
            } else {
                VStack(alignment: .leading, spacing: Theme.Space.row) {
                    HStack(spacing: Theme.Space.cardGap) {
                        setLabel
                        repsStepper(stacked: false)
                        checkButton
                    }
                    // Second line: the plate steps around the field, so a known weight needs no keyboard (#125).
                    HStack(spacing: Theme.Space.row) {
                        if previous != nil { copyPreviousButton }
                        Spacer(minLength: 0)
                        StepButton(delta: -WeightInput.step) { step($0) }
                        WeightField(training: training, exerciseID: exerciseID, set: set, focused: focused)
                        StepButton(delta: WeightInput.step) { step($0) }
                    }
                }
            }
        }
        .swipeActions(edge: .leading) { roleButton }
        .contextMenu {
            roleButton
            // Numbers and the unit read the same in every language.
            Button { step(WeightInput.smallStep) } label: {
                Label { Text(verbatim: "+\(WeightInput.text(for: WeightInput.smallStep)) kg") } icon: { Image(systemName: "plus") }
            }
            Button { step(-WeightInput.smallStep) } label: {
                Label { Text(verbatim: "−\(WeightInput.text(for: WeightInput.smallStep)) kg") } icon: { Image(systemName: "minus") }
            }
        }
        .accessibilityAction(named: set.isWarmup ? "Als Arbeitssatz" : "Als Aufwärmsatz") {
            training.toggleWarmup(exerciseID: exerciseID, setID: set.id)
        }
        .listRowBackground(set.done ? Color.kraftSoft : Color.surface)
        .sensoryFeedback(.success, trigger: set.done) { _, done in done }
    }

    private func step(_ delta: Double) {
        focused.wrappedValue = nil
        training.stepWeight(by: delta, exerciseID: exerciseID, setID: set.id)
    }

    private var copyPreviousButton: some View {
        Button("Wie Satz davor", systemImage: "arrow.turn.down.right") {
            training.copyPrevious(exerciseID: exerciseID, setID: set.id)
        }
        .labelStyle(.titleAndIcon)
        .buttonStyle(.bordered)
        .controlSize(.small)
        .tint(Color.inkSecondary)
        .accessibilityHint("Wiederholungen und Gewicht vom Satz davor")
    }

    /// A warm-up shows the flame and its number, so the reps keep their room; VoiceOver reads the full label.
    private var setLabel: some View {
        Group {
            if set.isWarmup {
                HStack(spacing: Theme.Space.unit) {
                    Image(systemName: "flame")
                    Text(label.split(separator: " ").last.map(String.init) ?? "")
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(label)
            } else {
                Text(label)
            }
        }
        .typeRole(.footnote)
        .foregroundStyle(Color.inkSecondary)
        .lineLimit(1)
        .fixedSize()
    }

    /// The system stepper only draws: its segments are 47 × 32 pt, and neither a frame nor
    /// `controlSize` makes them taller, so two 44 pt tall buttons over its halves take the taps
    /// (#238). VoiceOver gets one adjustable element instead. `stacked` at accessibility sizes puts
    /// "8 WH" above the stepper, each full width; beside it the reps had no room.
    private func repsStepper(stacked: Bool) -> some View {
        let reps = Text("\(set.reps) WH")
            .typeRole(.body)
            .monospacedDigit()
        return Group {
            if stacked {
                VStack(alignment: .leading, spacing: Theme.Space.row) {
                    reps
                    Stepper(value: repsBinding, in: Self.repsRange) { EmptyView() }
                        .labelsHidden()
                        .modifier(RepsTapArea(minus: repsTap(-1), plus: repsTap(1)))
                }
            } else {
                Stepper(value: repsBinding, in: Self.repsRange) { reps.lineLimit(1) }
                    .modifier(RepsTapArea(minus: repsTap(-1), plus: repsTap(1)))
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Wiederholungen")
        .accessibilityValue("\(set.reps) WH")
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: stepReps(1)
            case .decrement: stepReps(-1)
            @unknown default: break
            }
        }
    }

    private static let repsRange = 1...100
    /// Width of one segment of the system stepper, so each tap area sits on the half it covers.
    private static let stepperSegment: CGFloat = 47

    private func repsTap(_ delta: Int) -> some View {
        Button { stepReps(delta) } label: {
            Color.clear
                .frame(width: Self.stepperSegment, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!Self.repsRange.contains(set.reps + delta))
        .accessibilityHidden(true)
    }

    private func stepReps(_ delta: Int) {
        let next = set.reps + delta
        guard Self.repsRange.contains(next) else { return }
        training.setReps(next, exerciseID: exerciseID, setID: set.id)
    }

    private var checkButton: some View {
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
        .accessibilityLabel(set.done ? "\(label) erledigt" : "\(label) erledigen")
    }

    private var roleButton: some View {
        Button(set.isWarmup ? "Als Arbeitssatz" : "Als Aufwärmsatz", systemImage: set.isWarmup ? "dumbbell" : "flame") {
            training.toggleWarmup(exerciseID: exerciseID, setID: set.id)
        }
        .tint(Color.inkSecondary)
    }

    private var repsBinding: Binding<Int> {
        Binding(get: { set.reps }, set: { training.setReps($0, exerciseID: exerciseID, setID: set.id) })
    }
}

/// Puts two 44 pt tall tap areas over the trailing halves of a system stepper, which then only draws.
private struct RepsTapArea<Tap: View>: ViewModifier {
    let minus: Tap
    let plus: Tap

    func body(content: Content) -> some View {
        content
            .allowsHitTesting(false)
            .accessibilityHidden(true)
            .overlay(alignment: .trailing) {
                HStack(spacing: 0) {
                    minus
                    plus
                }
            }
            .frame(minHeight: 44)
    }
}

/// "−2,5" or "+2,5": one plate step on the weight, 44 pt tall for a sweaty thumb.
private struct StepButton: View {
    let delta: Double
    let step: (Double) -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let amount = WeightInput.text(for: abs(delta))
        Button { step(delta) } label: {
            Text(verbatim: delta < 0 ? "−\(amount)" : "+\(amount)")
                .monospacedDigit()
                // At accessibility sizes each button has half the row; wrap rather than clip (#238).
                .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
                .frame(minHeight: 32)
        }
        .buttonStyle(.bordered)
        .tint(Color.kraftInk)
        .frame(minHeight: 44)
        .accessibilityLabel(delta < 0 ? "\(amount) Kilogramm weniger" : "\(amount) Kilogramm mehr")
    }
}

/// The weight with its unit always visible. The text is the field's own state, so typing "62,"
/// is never rewritten mid-entry; every valid keystroke reaches the draft at once.
struct WeightField: View {
    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    let focused: FocusState<UUID?>.Binding
    @State private var text = ""
    /// 76 pt at the default size; at accessibility sizes the field grows with its digits.
    @ScaledMetric(relativeTo: .body) private var scaledWidth: CGFloat = 76
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        HStack(spacing: Theme.Space.unit) {
            TextField("0", text: $text)
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .monospacedDigit()
                .focused(focused, equals: set.id)
                .frame(minWidth: 40, minHeight: 44)
                .foregroundStyle(WeightInput.parse(text) == .invalid ? Color.danger : Color.ink)
                .accessibilityLabel("Gewicht in Kilogramm")
            Text("kg")
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
                .accessibilityHidden(true)
        }
        .frame(width: dynamicTypeSize.isAccessibilitySize ? nil : 76)
        .frame(minWidth: dynamicTypeSize.isAccessibilitySize ? scaledWidth : nil)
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
        // A step, "Wie Satz davor", or a prefill changes the weight from outside the field.
        .onChange(of: set.weightKg) { _, weight in
            if focused.wrappedValue != set.id { text = WeightInput.text(for: weight) }
        }
    }
}
