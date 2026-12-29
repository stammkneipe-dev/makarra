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

extension Binding where Value == SetValueSelection? {
    /// Opens, moves or closes the adjuster. Opening and closing run as one spring that carries the
    /// glass morph and the value's flight between chip and adjuster. Moving while open (WH | kg or
    /// another chip) leaves the adjuster in place: no flight, only its value changes.
    @MainActor func select(_ next: SetValueSelection?, reduceMotion: Bool) {
        if wrappedValue != nil, next != nil {
            withTransaction(Transaction(animation: nil)) { wrappedValue = next }
        } else {
            withAnimation(Theme.Motion.adjuster(reduceMotion: reduceMotion)) { wrappedValue = next }
        }
    }
}

/// The matched-geometry id of a value that flies between its chip and the adjuster. Off with
/// Reduce Motion, where the adjuster only crossfades.
struct ValueMorph: ViewModifier {
    let id: SetValueSelection
    let namespace: Namespace.ID
    let active: Bool

    func body(content: Content) -> some View {
        if active {
            content.matchedGeometryEffect(id: id, in: namespace)
        } else {
            content
        }
    }
}

/// The one adjuster of the live workout. It takes the place of the rest bar and "Satz erledigt"
/// in the floating bar, so it shows the rest time itself and can tick the set off. The set rows
/// stay one line. Holding − or + keeps stepping. Tapping the chip again, the list beside the
/// chips, or the tick closes it; VoiceOver closes it with escape.
struct SetAdjuster: View {
    let training: TrainingModel
    let draft: WorkoutDraft
    let current: SetValueSelection
    @Binding var selection: SetValueSelection?
    let focused: FocusState<UUID?>.Binding
    @Binding var invalidWeightSet: UUID?
    let valueMorph: Namespace.ID
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var weightInvalid: Bool { invalidWeightSet == current.setID }
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if let exercise = draft.exercises.first(where: { $0.id == current.exerciseID }),
           let set = exercise.sets.first(where: { $0.id == current.setID }) {
            let caption = String(localized: "\(exercise.name) · \(exercise.label(of: set, letter: draft.letter(of: exercise)))")
            VStack(spacing: dynamicTypeSize.isAccessibilitySize ? Theme.Space.unit : Theme.Space.cardGap) {
                header(caption)
                stepRow(set)
                platesLine(exercise, set)
                if !set.done { completionButton(caption) }
            }
            .padding(.horizontal, Theme.Space.cardPad)
            .padding(.vertical, dynamicTypeSize.isAccessibilitySize ? Theme.Space.row : Theme.Space.cardPad)
            .glassEffect(.regular, in: .rect(cornerRadius: Theme.Radius.card))
            .sensoryFeedback(.selection, trigger: current.field == .reps ? Double(set.reps) : set.weightKg)
            .accessibilityElement(children: .contain)
            .accessibilityAction(.escape, close)
            .accessibilityAction(named: "Schließen", close)
        }
    }

    private var motion: Animation { Theme.Motion.adjuster(reduceMotion: reduceMotion) }

    // MARK: - Header

    /// "Bankdrücken · Satz 2" with the running rest trailing, then WH | kg on its own row: beside
    /// the title the picker would squeeze a long exercise name. At accessibility sizes the rest
    /// goes under the title.
    @ViewBuilder
    private func header(_ caption: String) -> some View {
        let title = Text(caption)
            .font(dynamicTypeSize.isAccessibilitySize ? .footnote : .headline)
            .foregroundStyle(Color.ink)
            .lineLimit(2)
            .truncationMode(.middle)
            .fixedSize(horizontal: false, vertical: true)
        VStack(spacing: Theme.Space.row) {
            if dynamicTypeSize.isAccessibilitySize {
                HStack(alignment: .top, spacing: Theme.Space.row) {
                    VStack(alignment: .leading, spacing: 0) {
                        title
                        restTime
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    closeButton
                }
            } else {
                HStack(spacing: Theme.Space.row) {
                    title.frame(maxWidth: .infinity, alignment: .leading)
                    restTime
                    closeButton
                }
            }
            if dynamicTypeSize.isAccessibilitySize {
                HStack(spacing: Theme.Space.row) {
                    copyPreviousButton
                    fieldPicker
                    if current.field == .weight { keyboardButton }
                }
                .imageScale(.small)
            } else {
                fieldPicker
            }
        }
    }

    private var closeButton: some View {
        Button(action: close) {
            Label("Schließen", systemImage: "xmark.circle.fill")
                .labelStyle(.iconOnly)
                .font(.title3)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .tint(Color.inkSecondary)
    }

    /// "Pause 1:23": the rest bar is hidden while the adjuster is open; the rest keeps running.
    @ViewBuilder private var restTime: some View {
        if draft.stopwatch == nil, let endsAt = draft.rest.endsAt, endsAt > Date() {
            HStack(spacing: Theme.Space.unit) {
                Text(draft.rest.isInterval ? "Ausdauer" : "Pause")
                Text(timerInterval: endsAt.addingTimeInterval(-draft.rest.total)...endsAt, countsDown: true)
                    .monospacedDigit()
            }
            .typeRole(.footnote)
            .foregroundStyle(Color.inkSecondary)
            .lineLimit(1)
            .fixedSize()
        }
    }

    private var fieldPicker: some View {
        let field = Binding(get: { current.field }, set: { field in
            focused.wrappedValue = nil
            $selection.select(SetValueSelection(exerciseID: current.exerciseID, setID: current.setID, field: field), reduceMotion: reduceMotion)
        })
        return Picker("Wert", selection: field) {
            Text("WH").accessibilityLabel("Wiederholungen").tag(SetValueSelection.Field.reps)
            Text("kg").accessibilityLabel("Gewicht").tag(SetValueSelection.Field.weight)
        }
        .pickerStyle(.segmented)
    }

    private func close() {
        focused.wrappedValue = nil
        $selection.select(nil, reduceMotion: reduceMotion)
    }

    // MARK: - Value

    private func stepRow(_ set: WorkoutDraft.DraftSet) -> some View {
        HStack(spacing: Theme.Space.row) {
            if !dynamicTypeSize.isAccessibilitySize { copyPreviousButton }
            stepButton(-1, set: set)
            value(set)
                .frame(maxWidth: .infinity)
            stepButton(1, set: set)
            if !dynamicTypeSize.isAccessibilitySize {
                if current.field == .weight {
                    keyboardButton
                } else {
                    Color.clear.frame(width: 44, height: 44)
                }
            }
        }
    }

    /// The plates for the weight being edited (ADR-029): updates with every step, so the
    /// bar can be loaded straight from here.
    @ViewBuilder
    private func platesLine(_ exercise: WorkoutDraft.DraftExercise, _ set: WorkoutDraft.DraftSet) -> some View {
        if current.field == .weight, exercise.equipment == .barbell, let weightKg = set.weightKg {
            PlatesLine(
                result: platesPerSide(targetKg: weightKg, barKg: training.plateSettings.barKg, enabledPlates: training.plateSettings.enabledPlatesKg),
                settings: training.plateSettings,
                height: 34,
                maxWidth: 260
            )
        }
    }

    private func digits(_ set: WorkoutDraft.DraftSet) -> String {
        switch current.field {
        case .reps: "\(set.reps)"
        // A done set without a weight shows the 0 kg it logged; an open one stays "–" and is
        // explained underneath (#311).
        case .weight: set.weightKg.map { WeightInput.text(for: $0) } ?? (set.done ? "0" : "–")
        }
    }

    /// The big value. It is text, so ± and the WH | kg switch roll its digits; the weight field
    /// sits under it for the keyboard and shows only while typing.
    private func value(_ set: WorkoutDraft.DraftSet) -> some View {
        VStack(spacing: Theme.Space.unit) {
            valueField(set)
            // An empty weight is stored as 0 kg; say so before the set is checked off (#311).
            if current.field == .weight, weightInvalid, !set.done {
                Text(WeightInput.rangeMessage)
                    .font(.footnote)
                    .foregroundStyle(Color.danger)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isStaticText)
            } else if current.field == .weight, set.weightKg == nil, !set.done {
                Text("Ohne Eingabe: 0 kg Zusatzgewicht")
                    .font(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private var invalidWeightBinding: Binding<Bool> {
        Binding(
            get: { invalidWeightSet == current.setID },
            set: { invalid in
                if invalid {
                    invalidWeightSet = current.setID
                } else if invalidWeightSet == current.setID {
                    invalidWeightSet = nil
                }
            }
        )
    }

    private func valueField(_ set: WorkoutDraft.DraftSet) -> some View {
        let typing = current.field == .weight && focused.wrappedValue == set.id
        return ZStack {
            if current.field == .weight {
                // The field's own text state belongs to one set; a new set starts it afresh.
                WeightField(training: training, exerciseID: current.exerciseID, set: set, focused: focused, invalid: invalidWeightBinding, layout: .leading)
                    .typeRole(.metric)
                    .id(set.id)
                    .opacity(typing ? 1 : 0)
                    .accessibilityHidden(!typing)
            }
            HStack(alignment: .firstTextBaseline, spacing: Theme.Space.unit) {
                Text(verbatim: digits(set))
                    .typeRole(.metric)
                    .foregroundStyle(Color.ink)
                    .contentTransition(.numericText())
                Text(current.field == .reps ? "WH" : "kg")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
            }
            .lineLimit(1)
            .minimumScaleFactor(0.6)
            // Below the morph, so a switch rolls the digits without flying them.
            .animation(motion, value: digits(set))
            .animation(motion, value: current)
            .modifier(ValueMorph(id: current, namespace: valueMorph, active: !reduceMotion))
            .opacity(typing ? 0 : 1)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(current.field == .reps ? "Wiederholungen" : "Gewicht in Kilogramm")
            .accessibilityValue(accessibilityValue(set))
            .accessibilityAdjustableAction { direction in
                switch direction {
                case .increment: step(1, set: set)
                case .decrement: step(-1, set: set)
                @unknown default: break
                }
            }
            .accessibilityHidden(typing)
        }
    }

    /// The value, or for an empty weight what checking it off stores.
    private func accessibilityValue(_ set: WorkoutDraft.DraftSet) -> String {
        switch current.field {
        case .reps: return String(localized: "\(set.reps) Wiederholungen")
        case .weight:
            if let weight = set.weightKg { return "\(WeightInput.text(for: weight)) kg" }
            return set.done ? "0 kg" : String(localized: "Keine Eingabe, wird als 0 Kilogramm gespeichert")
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
        .disabled(current.field == .reps && !WorkoutDraft.DraftSet.repsRange.contains(set.reps + sign))
        .accessibilityLabel(stepLabel(sign))
    }

    private func stepLabel(_ sign: Int) -> String {
        let amount = WeightInput.text(for: WeightInput.step)
        switch (current.field, sign < 0) {
        case (.reps, true): return String(localized: "1 Wiederholung weniger")
        case (.reps, false): return String(localized: "1 Wiederholung mehr")
        case (.weight, true): return String(localized: "\(amount) Kilogramm weniger")
        case (.weight, false): return String(localized: "\(amount) Kilogramm mehr")
        }
    }

    private func step(_ sign: Int, set: WorkoutDraft.DraftSet) {
        focused.wrappedValue = nil
        switch current.field {
        case .reps: training.stepReps(by: sign, exerciseID: current.exerciseID, setID: set.id)
        case .weight: training.stepWeight(by: Double(sign) * WeightInput.step, exerciseID: current.exerciseID, setID: set.id)
        }
    }

    /// Disabled rather than hidden where it would change nothing, so the step row keeps its shape.
    private var copyPreviousButton: some View {
        Button {
            focused.wrappedValue = nil
            training.copyPrevious(exerciseID: current.exerciseID, setID: current.setID)
        } label: {
            Label("Wie Satz davor", systemImage: "arrow.turn.down.right")
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .tint(Color.ink)
        .disabled(!draft.canCopyPrevious(exerciseID: current.exerciseID, setID: current.setID))
        .accessibilityHint("Wiederholungen und Gewicht vom Satz davor")
    }

    private var keyboardButton: some View {
        let typing = focused.wrappedValue == current.setID
        return Button {
            focused.wrappedValue = typing ? nil : current.setID
        } label: {
            Label(typing ? "Fertig" : "Tastatur", systemImage: typing ? "keyboard.chevron.compact.down" : "keyboard")
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .tint(Color.ink)
    }

    private func completionButton(_ caption: String) -> some View {
        Button {
            focused.wrappedValue = nil
            Task { await training.toggleSet(exerciseID: current.exerciseID, setID: current.setID) }
        } label: {
            Group {
                if dynamicTypeSize.isAccessibilitySize {
                    Text("Satz erledigt")
                } else {
                    Label("Satz erledigt", systemImage: "checkmark")
                }
            }
            .frame(maxWidth: .infinity)
        }
        .trainingAction()
        .disabled(current.field == .weight && weightInvalid)
        .accessibilityLabel("\(caption) erledigen")
    }
}
