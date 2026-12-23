import SwiftUI

/// A strength set in the live workout: one line of set number, a reps chip, a weight chip and the
/// check that starts its rest. A chip opens the shared `SetAdjuster` in the floating bar, so the
/// row never grows. Swipe or long-press switches it between warm-up and work set (ADR-009).
struct SetRow: View {
    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    /// "Aufwärmen 1" or "Satz 1", from `DraftExercise.label(of:)`.
    let label: String
    /// Set while the bar acts on this set: "Als Nächstes" or "Läuft" (#310).
    let status: SetHighlight.Status?
    let focused: FocusState<UUID?>.Binding
    @Binding var selection: SetValueSelection?
    /// True while the weight field holds text outside `WeightInput.range` (#41).
    let weightInvalid: Bool
    let valueMorph: Namespace.ID
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// The optional second line with set type, RPE and RIR (#288); closed by default.
    @State private var showsEffort = false

    private var canCopyPrevious: Bool {
        training.draft?.canCopyPrevious(exerciseID: exerciseID, setID: set.id) == true
    }

    /// The barbell hint for this set's weight (ADR-029); warm-ups count like work sets,
    /// done sets show nothing (#275). Nil keeps the row exactly as it was.
    private var plateHint: PlatesPerSide? {
        guard let weightKg = set.weightKg, !set.done, isBarbell else { return nil }
        return platesPerSide(targetKg: weightKg, barKg: training.plateSettings.barKg, enabledPlates: training.plateSettings.enabledPlatesKg)
    }

    private var isBarbell: Bool {
        training.draft?.exercises.first { $0.id == exerciseID }?.equipment == .barbell
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            rowLine
            // At accessibility sizes the caption lives inside rowLine, where the compact
            // spacing keeps it clear of the floating bar.
            if let plateHint, !dynamicTypeSize.isAccessibilitySize {
                platesLine(plateHint)
            }
            if showsEffort {
                effortRow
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
        // Ticked from the adjuster the row is out of the animation's transaction; this fades it in.
        // A done set is plain paper with a filled check; only the set the bar acts on is tinted.
        .listRowBackground(rowBackground.animation(.smooth, value: set.done))
        .sensoryFeedback(.success, trigger: set.done) { _, done in done }
    }

    /// The soft kraft of the set the bar acts on, paper everywhere else.
    private var rowBackground: Color {
        status == nil ? Color.surface : Color.kraftSoft
    }

    private var rowLine: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            // The set label below carries the status for VoiceOver, so it is said once.
            if let status { SetStatusHint(status: status, tint: Color.kraftInk).accessibilityHidden(true) }
            Group {
                // At accessibility sizes the chips share a second line (#141, #238); beside the label
                // they would break per letter.
                if dynamicTypeSize.isAccessibilitySize {
                    VStack(alignment: .leading, spacing: Theme.Space.unit) {
                        HStack {
                            setLabel
                            Spacer(minLength: Theme.Space.row)
                            effortButton
                            checkButton
                        }
                        HStack(spacing: Theme.Space.row) {
                            chip(.reps)
                            chip(.weight)
                        }
                        if let plateHint { platesLine(plateHint) }
                    }
                } else {
                    // Label and chips share one width, so the values form columns across all sets.
                    HStack(spacing: Theme.Space.row) {
                        setLabel
                            .frame(minWidth: labelWidth, alignment: .leading)
                        chip(.reps)
                            .frame(minWidth: chipWidth)
                        chip(.weight)
                            .frame(minWidth: chipWidth)
                        Spacer(minLength: 0)
                        effortButton
                        checkButton
                    }
                }
            }
        }
    }

    /// Opens the second line; the icon fills once a set type or rating is recorded.
    private var effortButton: some View {
        Button { showsEffort.toggle() } label: {
            Image(systemName: showsEffort ? "chevron.up.circle" : set.hasEffort ? "ellipsis.circle.fill" : "ellipsis.circle")
                .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                .foregroundStyle(set.hasEffort ? Color.kraft : Color.inkTertiary)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .accessibilityLabel("Satzeinstellungen")
        .accessibilityHint("Satztyp, RPE und RIR")
    }

    /// Set type, RPE and RIR as three compact menus (#288); the row grows only while it is open.
    private var effortRow: some View {
        HStack(spacing: Theme.Space.row) {
            Menu {
                ForEach(SetType.allCases, id: \.self) { type in
                    Button { training.setSetType(type, exerciseID: exerciseID, setID: set.id) } label: {
                        Text(type.title)
                    }
                }
            } label: {
                effortChip("Satztyp", (set.setType ?? .normal).title)
            }
            Menu { rpeOptions } label: {
                effortChip("RPE", set.rpe.map(ratingText) ?? "–")
            }
            Menu { rirOptions } label: {
                effortChip("RIR", set.rir.map { String($0) } ?? "–")
            }
            Spacer(minLength: 0)
        }
        .padding(.bottom, Theme.Space.unit)
    }

    /// RPE in half steps from 6 to 10, plus a clear entry. RIR goes from 0 (failure) to 5.
    @ViewBuilder
    private var rpeOptions: some View {
        clearRating { training.setRPE(nil, exerciseID: exerciseID, setID: set.id) }
        ForEach(Array(stride(from: 6.0, through: 10.0, by: 0.5)), id: \.self) { value in
            Button { training.setRPE(value, exerciseID: exerciseID, setID: set.id) } label: {
                Text(set.rpe == value ? "✓ " + ratingText(value) : ratingText(value))
            }
        }
    }

    @ViewBuilder
    private var rirOptions: some View {
        clearRating { training.setRIR(nil, exerciseID: exerciseID, setID: set.id) }
        ForEach(0...5, id: \.self) { value in
            Button { training.setRIR(value, exerciseID: exerciseID, setID: set.id) } label: {
                Text(set.rir == value ? "✓ \(value)" : "\(value)")
            }
        }
    }

    private func clearRating(_ clear: @escaping () -> Void) -> some View {
        Button(action: clear) { Text(verbatim: "–") }
    }

    private func ratingText(_ value: Double) -> String {
        value.formatted(.number.precision(.fractionLength(0...1)))
    }

    private func effortChip(_ title: String, _ value: String) -> some View {
        HStack(spacing: Theme.Space.unit) {
            Text(title).typeRole(.caption).foregroundStyle(Color.inkSecondary)
            Text(value).typeRole(.footnote).monospacedDigit()
        }
        .padding(.horizontal, Theme.Space.row)
        .frame(minHeight: 36)
        .background(Color.paper, in: Capsule())
    }

    private func platesLine(_ hint: PlatesPerSide) -> some View {
        PlatesLine(result: hint, settings: training.plateSettings)
            // The caption starts at the weight column, not under the set number,
            // and keeps at least 4 pt to the separator (2 pt come from the row inset).
            .padding(.leading, dynamicTypeSize.isAccessibilitySize ? 0 : labelWidth + chipWidth + Theme.Space.row * 2)
            .padding(.bottom, Theme.Space.unit / 2)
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

    /// "1" for "Satz 1", "A1" in a superset, the flame and its number for a warm-up; VoiceOver
    /// reads the full label.
    private var setLabel: some View {
        HStack(spacing: Theme.Space.unit / 2) {
            if set.isWarmup { Image(systemName: "flame") }
            Text(verbatim: label.split(separator: " ").last.map(String.init) ?? label)
                .monospacedDigit()
                .accessibilityRepresentation { EmptyView() }
                .accessibilityHidden(true)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(status.map { "\(label), \(SetStatusHint.speech($0))" } ?? label)
        .typeRole(.footnote)
        .foregroundStyle(Color.ink)
        // On its own line at accessibility sizes the label may wrap rather than clip.
        .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
        .fixedSize(horizontal: !dynamicTypeSize.isAccessibilitySize, vertical: false)
    }

    private func chip(_ field: SetValueSelection.Field) -> some View {
        let value = SetValueSelection(exerciseID: exerciseID, setID: set.id, field: field)
        return ValueChip(field: field, set: set, selected: selection == value, value: value, valueMorph: valueMorph, morphs: !reduceMotion) {
            focused.wrappedValue = nil
            $selection.select(selection == value ? nil : value, reduceMotion: reduceMotion)
        } adjust: { sign in
            switch field {
            case .reps: training.stepReps(by: sign, exerciseID: exerciseID, setID: set.id)
            case .weight: step(Double(sign) * WeightInput.step)
            }
        }
    }

    /// Fits "10", "A10" and a warm-up's flame and number.
    @ScaledMetric(relativeTo: .footnote) private var labelWidth: CGFloat = 32
    /// Fits "100 WH" and "500 kg", so both columns keep one width.
    @ScaledMetric(relativeTo: .body) private var chipWidth: CGFloat = 84

    private var checkButton: some View {
        Button {
            focused.wrappedValue = nil
            Task { await training.toggleSet(exerciseID: exerciseID, setID: set.id) }
        } label: {
            Image(systemName: set.done ? "checkmark.circle.fill" : "circle")
                .font(.title2)
                // A symbol, not information: its 44 pt target stays, the glyph need not grow to AX5.
                .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                .foregroundStyle(set.done ? Color.kraft : Color.inkTertiary)
                .contentTransition(.symbolEffect(.replace))
                .symbolEffect(.bounce, value: set.done)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .disabled(weightInvalid && !set.done)
        // A done set reopens; an open one is checked off.
        .accessibilityLabel(set.done ? "\(label) wieder öffnen" : "\(label) erledigen")
    }

    private var roleButton: some View {
        Button(set.isWarmup ? "Als Arbeitssatz" : "Als Aufwärmsatz", systemImage: set.isWarmup ? "dumbbell" : "flame") {
            training.toggleWarmup(exerciseID: exerciseID, setID: set.id)
        }
        .tint(Color.inkSecondary)
    }
}

/// "8 WH" or "60 kg" as text on a soft paper fill, no border: ink digits, a smaller unit in
/// inkSecondary. On a done row's kraftSoft the fill is surface. Selected, it has the kraftSoft fill
/// and kraft outline of the value the adjuster changes, and its digits fly there and back. VoiceOver
/// reads it as one adjustable element; activating it opens the adjuster, where the weight can be typed.
private struct ValueChip: View {
    let field: SetValueSelection.Field
    let set: WorkoutDraft.DraftSet
    let selected: Bool
    let value: SetValueSelection
    let valueMorph: Namespace.ID
    let morphs: Bool
    let select: () -> Void
    let adjust: (Int) -> Void

    var body: some View {
        Button(action: select) {
            Group {
                // Selected, the adjuster holds the matched copy; this one stays put and fades.
                if selected {
                    digitsAndUnit
                } else {
                    digitsAndUnit
                        .modifier(ValueMorph(id: value, namespace: valueMorph, active: morphs))
                }
            }
            .padding(.horizontal, Theme.Space.row)
            .frame(maxWidth: .infinity, minHeight: 36)
            .background(fill, in: shape)
            .accessibilityRepresentation { EmptyView() }
            .accessibilityHidden(true)
            .overlay {
                if selected { shape.strokeBorder(Color.kraft, lineWidth: 1.5) }
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(field == .reps ? "Wiederholungen" : "Gewicht in Kilogramm")
        .accessibilityValue(accessibilityValue)
        .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: adjust(1)
            case .decrement: adjust(-1)
            @unknown default: break
            }
        }
    }

    @ViewBuilder private var digitsAndUnit: some View {
        if field == .weight, set.weightKg == nil, !set.done {
            // No weight entered is a choice to make, not a value: "–" left open what checking
            // the set would store (#311). A done set without a weight shows the 0 kg it logged.
            HStack(spacing: Theme.Space.unit) {
                Image(systemName: "plus.circle")
                Text("Gewicht")
            }
            .font(.footnote)
            .foregroundStyle(Color.inkSecondary)
            .lineLimit(1)
            .minimumScaleFactor(0.8)
        } else {
            HStack(alignment: .firstTextBaseline, spacing: Theme.Space.unit / 2) {
                Text(verbatim: digits)
                    .typeRole(.body)
                    .monospacedDigit()
                    .foregroundStyle(Color.ink)
                    .contentTransition(.numericText())
                    .animation(.smooth, value: digits)
                Text(unit)
                    .typeRole(.caption)
                    .foregroundStyle(Color.ink)
            }
            .lineLimit(1)
        }
    }

    /// What the chip reads in VoiceOver: the value, or for an empty weight what checking it off
    /// would store.
    private var accessibilityValue: String {
        switch field {
        case .reps: return String(localized: "\(set.reps) Wiederholungen")
        case .weight:
            if let weight = set.weightKg { return "\(WeightInput.text(for: weight)) kg" }
            return set.done ? "0 kg" : String(localized: "Keine Eingabe, wird als 0 Kilogramm gespeichert")
        }
    }

    private var fill: Color {
        if selected { return Color.kraftSoft }
        return set.done ? Color.surface : Color.paper
    }

    private var shape: RoundedRectangle { RoundedRectangle(cornerRadius: Theme.Radius.chip) }

    /// A done set without a weight reads the 0 kg it logged; an open one shows the action instead.
    private var digits: String {
        switch field {
        case .reps: "\(set.reps)"
        case .weight: set.weightKg.map { WeightInput.text(for: $0) } ?? (set.done ? "0" : "–")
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
    /// Set while the typed text cannot be parsed or is outside `WeightInput.range` (#41).
    let invalid: Binding<Bool>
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
                .foregroundStyle(invalid.wrappedValue ? Color.danger : Color.ink)
                .accessibilityLabel("Gewicht in Kilogramm")
                .accessibilityValue(invalid.wrappedValue ? WeightInput.rangeMessage : WeightInput.text(for: set.weightKg))
                .accessibilityHint(invalid.wrappedValue ? WeightInput.rangeMessage : "")
            Text("kg")
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
                .accessibilityHidden(true)
        }
        .modifier(WeightFieldFrame(layout: layout, accessibilitySize: dynamicTypeSize.isAccessibilitySize, scaledWidth: scaledWidth))
        .contentShape(Rectangle())
        .onTapGesture { focused.wrappedValue = set.id }
        .onAppear {
            text = WeightInput.text(for: set.weightKg)
            invalid.wrappedValue = false
        }
        .onChange(of: text) { _, new in
            let wasInvalid = invalid.wrappedValue
            switch WeightInput.parse(new) {
            case .empty:
                invalid.wrappedValue = false
                training.setWeight(nil, exerciseID: exerciseID, setID: set.id)
            case .value(let weight):
                invalid.wrappedValue = false
                training.setWeight(weight, exerciseID: exerciseID, setID: set.id)
            case .invalid:
                invalid.wrappedValue = true
                if !wasInvalid { VoiceOverAnnouncer.post(WeightInput.rangeMessage) }
            }
        }
        .onChange(of: focused.wrappedValue == set.id) { _, isFocused in
            if !isFocused, !invalid.wrappedValue { text = WeightInput.text(for: set.weightKg) }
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

/// "Als Nächstes" or "Läuft" above the values of the one set the bar acts on (#310). A word, not
/// only a tint, so the marking reads without colour.
struct SetStatusHint: View {
    let status: SetHighlight.Status
    var tint: Color = .kraftInk

    var body: some View {
        Text(title)
            .font(.footnote)
            .foregroundStyle(tint)
            .fixedSize(horizontal: false, vertical: true)
    }

    private var title: LocalizedStringKey {
        switch status {
        case .next: "Als Nächstes"
        case .running: "Läuft"
        }
    }

    /// The same status for a VoiceOver label.
    static func speech(_ status: SetHighlight.Status) -> String {
        switch status {
        case .next: String(localized: "Als Nächstes")
        case .running: String(localized: "Läuft")
        }
    }
}
