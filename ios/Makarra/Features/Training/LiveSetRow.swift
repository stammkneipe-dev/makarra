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
                    // Reps and weight read the same way: the value at the leading edge, then its
                    // two buttons sharing the row (#238).
                    stackedReps
                    WeightField(training: training, exerciseID: exerciseID, set: set, focused: focused, layout: .leading)
                    HStack(spacing: Theme.Space.row) {
                        StepButton(delta: -WeightInput.step) { step($0) }
                        StepButton(delta: WeightInput.step) { step($0) }
                    }
                    if previous != nil { stackedCopyPreviousButton }
                }
            } else {
                // Two lines with the same columns: the label column and the buttons have fixed widths
                // and the value column takes the rest, so reps and weight sit exactly under each other
                // and the weight steps need no keyboard (#125). The check is centred across both.
                HStack(spacing: Theme.Space.cardGap) {
                    VStack(spacing: Theme.Space.row) {
                        HStack(spacing: Theme.Space.row) {
                            labelCell
                            StepCapsule(title: "−1") { stepReps(-1) }
                                .disabled(!Self.repsRange.contains(set.reps - 1))
                                .accessibilityLabel("1 Wiederholung weniger")
                            repsValue
                            StepCapsule(title: "+1") { stepReps(1) }
                                .disabled(!Self.repsRange.contains(set.reps + 1))
                                .accessibilityLabel("1 Wiederholung mehr")
                        }
                        HStack(spacing: Theme.Space.row) {
                            copyPreviousCell
                            StepButton(delta: -WeightInput.step) { step($0) }
                            WeightField(training: training, exerciseID: exerciseID, set: set, focused: focused, layout: .centred(minWidth: valueWidth))
                            StepButton(delta: WeightInput.step) { step($0) }
                        }
                    }
                    checkButton
                }
            }
        }
        .swipeActions(edge: .leading) { roleButton }
        .contextMenu {
            roleButton
            if previous != nil { copyPreviousMenuButton }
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

    private func copyPrevious() {
        focused.wrappedValue = nil
        training.copyPrevious(exerciseID: exerciseID, setID: set.id)
    }

    /// Under the set label: the arrow alone, its tap area the whole cell. Without a previous set the
    /// cell stays empty and the columns keep their place.
    @ViewBuilder private var copyPreviousCell: some View {
        if previous != nil {
            Button(action: copyPrevious) {
                Image(systemName: "arrow.turn.down.right")
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                    .frame(width: labelWidth, alignment: .leading)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.borderless)
            .accessibilityLabel("Wie Satz davor")
            .accessibilityHint("Wiederholungen und Gewicht vom Satz davor")
        } else {
            Color.clear.frame(width: labelWidth, height: 44)
        }
    }

    /// At accessibility sizes: as wide as the step buttons above it.
    private var stackedCopyPreviousButton: some View {
        Button(action: copyPrevious) {
            Label("Wie Satz davor", systemImage: "arrow.turn.down.right")
                .frame(maxWidth: .infinity, minHeight: 32)
        }
        .buttonStyle(.bordered)
        .tint(Color.inkSecondary)
        .frame(minHeight: 44)
        .accessibilityHint("Wiederholungen und Gewicht vom Satz davor")
    }

    private var copyPreviousMenuButton: some View {
        Button("Wie Satz davor", systemImage: "arrow.turn.down.right", action: copyPrevious)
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

    /// The label column: one width for every row, so "Satz 1" and "Satz 10" leave the columns in place.
    private var labelCell: some View {
        setLabel
            .frame(width: labelWidth, alignment: .leading)
    }

    /// "8 WH" in the value column, which takes the row's free width like the weight field under it.
    /// VoiceOver reads it as the one adjustable reps element; the capsules beside it are hidden there.
    private var repsValue: some View {
        Text("\(set.reps) WH")
            .typeRole(.body)
            .monospacedDigit()
            .lineLimit(1)
            .frame(minWidth: valueWidth, maxWidth: .infinity, minHeight: 44)
            .modifier(RepsAccessibility(reps: set.reps, step: stepReps))
    }

    /// At accessibility sizes: "8 WH", then "−1" and "+1" sharing the row like the weight steps;
    /// the system stepper would be a small island at the end of the line.
    private var stackedReps: some View {
        VStack(alignment: .leading, spacing: Theme.Space.row) {
            Text("\(set.reps) WH")
                .typeRole(.body)
                .monospacedDigit()
            HStack(spacing: Theme.Space.row) {
                StepCapsule(title: "−1") { stepReps(-1) }
                    .disabled(!Self.repsRange.contains(set.reps - 1))
                StepCapsule(title: "+1") { stepReps(1) }
                    .disabled(!Self.repsRange.contains(set.reps + 1))
            }
        }
        // The list row would squeeze the gap between "8 WH" and its buttons otherwise.
        .fixedSize(horizontal: false, vertical: true)
        .modifier(RepsAccessibility(reps: set.reps, step: stepReps))
    }

    private static let repsRange = 1...100
    /// Fits "Satz 10" and a warm-up's flame and number, and the arrow of "Wie Satz davor" below.
    @ScaledMetric(relativeTo: .footnote) private var labelWidth: CGFloat = 56
    /// Fits "100 WH" and "500 kg"; reps and weight share it so their values line up.
    @ScaledMetric(relativeTo: .body) private var valueWidth: CGFloat = 76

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
}

/// The reps as one adjustable VoiceOver element, whichever buttons draw them.
private struct RepsAccessibility: ViewModifier {
    let reps: Int
    let step: (Int) -> Void

    func body(content: Content) -> some View {
        content
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Wiederholungen")
            .accessibilityValue("\(reps) WH")
            .accessibilityAdjustableAction { direction in
                switch direction {
                case .increment: step(1)
                case .decrement: step(-1)
                @unknown default: break
                }
            }
    }
}

/// "−1" or "+1": one step on the weight, 44 pt tall for a sweaty thumb.
private struct StepButton: View {
    let delta: Double
    let step: (Double) -> Void

    var body: some View {
        let amount = WeightInput.text(for: abs(delta))
        StepCapsule(title: delta < 0 ? "−\(amount)" : "+\(amount)") { step(delta) }
            .accessibilityLabel(delta < 0 ? "\(amount) Kilogramm weniger" : "\(amount) Kilogramm mehr")
    }
}

/// A bordered step button with a number on it. At accessibility sizes two of them share a row
/// in equal halves and wrap rather than clip (#238).
private struct StepCapsule: View {
    let title: String
    let action: () -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let stacked = dynamicTypeSize.isAccessibilitySize
        Button(action: action) {
            Text(verbatim: title)
                .monospacedDigit()
                .lineLimit(stacked ? nil : 1)
                // Side by side, "−1" and "+1" get one width, so the columns of the set rows line up.
                .frame(minWidth: stacked ? nil : 28, maxWidth: stacked ? .infinity : nil, minHeight: 32)
        }
        .buttonStyle(.bordered)
        .tint(Color.kraftInk)
        .frame(minHeight: 44)
    }
}

/// The weight with its unit always visible. The text is the field's own state, so typing "62,"
/// is never rewritten mid-entry; every valid keystroke reaches the draft at once.
struct WeightField: View {
    /// Where the digits and "kg" sit in the field's frame.
    enum Layout: Equatable {
        /// Digits flush against "kg" at the trailing edge, 76 pt wide (the hold row).
        case trailing
        /// "60 kg" centred in a column at least `minWidth` wide, under the reps of the set grid.
        case centred(minWidth: CGFloat)
        /// On its own line at the card's leading edge (SetRow at accessibility sizes): as wide as
        /// its digits, so "kg" follows them instead of the trailing edge.
        case leading

        var centresValue: Bool {
            if case .centred = self { true } else { false }
        }
    }

    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    let focused: FocusState<UUID?>.Binding
    var layout: Layout = .trailing
    @State private var text = ""
    /// 76 pt at the default size; at accessibility sizes the field grows with its digits.
    @ScaledMetric(relativeTo: .body) private var scaledWidth: CGFloat = 76
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        // Hugging its digits, the field would touch "kg" at accessibility sizes.
        HStack(spacing: layout == .leading ? Theme.Space.row : Theme.Space.unit) {
            TextField("0", text: $text)
                .keyboardType(.decimalPad)
                .multilineTextAlignment(layout == .trailing ? .trailing : .leading)
                .monospacedDigit()
                .focused(focused, equals: set.id)
                .fixedSize(horizontal: layout != .trailing, vertical: false)
                // Centred, a wider field would push its digits off the column's middle.
                .frame(minWidth: layout.centresValue ? nil : 40, minHeight: 44)
                .foregroundStyle(WeightInput.parse(text) == .invalid ? Color.danger : Color.ink)
                .accessibilityLabel("Gewicht in Kilogramm")
            Text("kg")
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
                .accessibilityHidden(true)
        }
        .modifier(WeightFieldFrame(layout: layout, accessibilitySize: dynamicTypeSize.isAccessibilitySize, scaledWidth: scaledWidth))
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

private struct WeightFieldFrame: ViewModifier {
    let layout: WeightField.Layout
    let accessibilitySize: Bool
    let scaledWidth: CGFloat

    func body(content: Content) -> some View {
        switch layout {
        case .trailing:
            content
                .frame(width: accessibilitySize ? nil : 76)
                .frame(minWidth: accessibilitySize ? scaledWidth : nil)
        case .centred(let minWidth):
            content.frame(minWidth: minWidth, maxWidth: .infinity)
        case .leading:
            content
        }
    }
}
