import SwiftUI

/// A strength set in the live workout: one line of label, a reps chip, a weight chip and the check
/// that starts its rest. A chip selects its value for the shared `SetAdjuster` above the floating
/// bar, so the row never grows. Swipe or long-press switches it between warm-up and work set (ADR-009).
struct SetRow: View {
    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    /// "Aufwärmen 1" or "Satz 1", from `DraftExercise.label(of:)`.
    let label: String
    let focused: FocusState<UUID?>.Binding
    @Binding var selection: SetValueSelection?
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var canCopyPrevious: Bool {
        training.draft?.canCopyPrevious(exerciseID: exerciseID, setID: set.id) == true
    }

    var body: some View {
        Group {
            // At accessibility sizes the chips share a second line (#141, #238); beside the label
            // they would break per letter.
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: Theme.Space.row) {
                    HStack {
                        setLabel
                        Spacer(minLength: Theme.Space.row)
                        checkButton
                    }
                    HStack(spacing: Theme.Space.row) {
                        chip(.reps)
                        chip(.weight)
                    }
                }
            } else {
                // Label and chips have fixed widths, so the values form columns across all sets.
                HStack(spacing: Theme.Space.row) {
                    setLabel
                        .frame(width: labelWidth, alignment: .leading)
                    chip(.reps)
                        .frame(width: chipWidth)
                    chip(.weight)
                        .frame(width: chipWidth)
                    Spacer(minLength: 0)
                    checkButton
                }
            }
        }
        .listRowInsets(.vertical, Theme.Space.unit / 2)
        .swipeActions(edge: .leading) { roleButton }
        .contextMenu {
            roleButton
            if canCopyPrevious { copyPreviousMenuButton }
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

    private var copyPreviousMenuButton: some View {
        Button("Wie Satz davor", systemImage: "arrow.turn.down.right") {
            focused.wrappedValue = nil
            training.copyPrevious(exerciseID: exerciseID, setID: set.id)
        }
    }

    /// A warm-up shows the flame and its number; VoiceOver reads the full label.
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
        // On its own line at accessibility sizes the label may wrap rather than clip.
        .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
        .fixedSize(horizontal: !dynamicTypeSize.isAccessibilitySize, vertical: false)
    }

    private func chip(_ field: SetValueSelection.Field) -> some View {
        let value = SetValueSelection(exerciseID: exerciseID, setID: set.id, field: field)
        return ValueChip(field: field, set: set, selected: selection == value) {
            focused.wrappedValue = nil
            selection = selection == value ? nil : value
        } adjust: { sign in
            switch field {
            case .reps: training.stepReps(by: sign, exerciseID: exerciseID, setID: set.id)
            case .weight: step(Double(sign) * WeightInput.step)
            }
        }
    }

    /// Fits "Satz 10" and a warm-up's flame and number.
    @ScaledMetric(relativeTo: .footnote) private var labelWidth: CGFloat = 52
    /// Fits "100 WH" and "500 kg", so both columns keep one width.
    @ScaledMetric(relativeTo: .body) private var chipWidth: CGFloat = 84

    private var checkButton: some View {
        Button {
            focused.wrappedValue = nil
            Task { await training.toggleSet(exerciseID: exerciseID, setID: set.id) }
        } label: {
            Image(systemName: set.done ? "checkmark.circle.fill" : "circle")
                .font(.title2)
                .foregroundStyle(set.done ? Color.kraft : Color.inkTertiary)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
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

/// "8 WH" or "60 kg" as a soft chip: ink digits, the unit in inkSecondary. Selected, it has the
/// kraft outline of the value the adjuster changes. VoiceOver reads it as one adjustable element
/// and activating it opens the adjuster, where the weight can be typed.
private struct ValueChip: View {
    let field: SetValueSelection.Field
    let set: WorkoutDraft.DraftSet
    let selected: Bool
    let select: () -> Void
    let adjust: (Int) -> Void

    var body: some View {
        Button(action: select) {
            HStack(alignment: .firstTextBaseline, spacing: Theme.Space.unit) {
                Text(verbatim: digits)
                    .typeRole(.body)
                    .monospacedDigit()
                    .foregroundStyle(Color.ink)
                    .contentTransition(.numericText())
                Text(unit)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
            }
            .lineLimit(1)
            .padding(.horizontal, Theme.Space.row)
            .frame(maxWidth: .infinity, minHeight: 36)
            .background(selected ? Color.kraftSoft : Color.surface, in: shape)
            .overlay {
                shape.strokeBorder(selected ? Color.kraft : Color.hairline, lineWidth: selected ? 2 : Theme.Size.cardStroke)
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(field == .reps ? "Wiederholungen" : "Gewicht in Kilogramm")
        .accessibilityValue(field == .reps ? "\(set.reps) WH" : set.weightKg.map { "\(WeightInput.text(for: $0)) kg" } ?? String(localized: "leer"))
        .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: adjust(1)
            case .decrement: adjust(-1)
            @unknown default: break
            }
        }
    }

    private var shape: RoundedRectangle { RoundedRectangle(cornerRadius: Theme.Radius.chip) }

    /// An empty weight reads "–", so the column keeps its shape.
    private var digits: String {
        switch field {
        case .reps: "\(set.reps)"
        case .weight: set.weightKg.map { WeightInput.text(for: $0) } ?? "–"
        }
    }

    private var unit: LocalizedStringKey { field == .reps ? "WH" : "kg" }
}

/// The weight with its unit always visible. The text is the field's own state, so typing "62,"
/// is never rewritten mid-entry; every valid keystroke reaches the draft at once.
struct WeightField: View {
    /// Where the digits and "kg" sit in the field's frame.
    enum Layout: Equatable {
        /// Digits flush against "kg" at the trailing edge, 76 pt wide (the hold row).
        case trailing
        /// As wide as its digits, so "kg" follows them (the set adjuster).
        case leading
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
                .frame(minWidth: 40, minHeight: 44)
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
        case .leading:
            content
        }
    }
}
