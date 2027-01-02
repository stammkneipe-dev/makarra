import SwiftUI

struct WorkoutMetaSection: View {
    let editor: WorkoutEditor
    @State private var notes = ""
    @FocusState private var notesFocused: Bool
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        if let latest = editor.today?.noon() {
            let layout = typeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
                : AnyLayout(HStackLayout())
            layout {
                ScaledLabel(
                    text: String(localized: "Datum"), style: .body,
                    colorName: typeSize.isAccessibilitySize ? "inkSecondary" : "ink"
                )
                .accessibilityHidden(true)
                if !typeSize.isAccessibilitySize { Spacer(minLength: 0) }
                picker(latest)
                    .labelsHidden()
                    .accessibilityLabel(Text("Datum"))
            }
        }
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text("Notizen")
                .font(.subheadline)
                .foregroundStyle(Color.inkSecondary)
                .accessibilityHidden(true)
            TextField("Notizen", text: $notes, axis: .vertical)
                .focused($notesFocused)
                .accessibilityLabel(Text("Notizen"))
                .onSubmit { notesFocused = false }
        }
        .padding(.vertical, Theme.Space.unit)
        .onAppear { notes = editor.notes ?? "" }
        .onChange(of: editor.notes) { _, value in
            if !notesFocused { notes = value ?? "" }
        }
        .onChange(of: notesFocused) { _, focused in
            if !focused { save() }
        }
        .onDisappear {
            if notesFocused { save() }
        }
    }

    private func picker(_ latest: Date) -> some View {
        DatePicker("Datum", selection: date, in: ...latest, displayedComponents: .date)
            .disabled(editor.saving)
    }

    private var date: Binding<Date> {
        Binding(
            get: { editor.workout.performedOn.noon() ?? Date() },
            set: { picked in
                guard let day = CalendarDate.today(now: picked, timeZone: .current) else { return }
                Task { await editor.setDate(day) }
            }
        )
    }

    private func save() {
        let text = notes
        Task { await editor.setNotes(text) }
    }
}

struct EditableExerciseSection: View {
    let editor: WorkoutEditor
    let exercise: WorkoutExercise
    @State private var confirmingDelete = false

    var body: some View {
        Section {
            HStack(alignment: .top, spacing: Theme.Space.row) {
                ExerciseHeading(editor: editor, exercise: exercise)
                Spacer(minLength: 0)
                exerciseActions
            }
            ForEach(exercise.allSets) { set in
                EditableSetRow(editor: editor, exercise: exercise, set: set)
            }
            Button { Task { await editor.appendSet(to: exercise) } } label: {
                Label("Satz hinzufügen", systemImage: "plus").font(.headline)
            }
            .disabled(editor.saving)
            if exercise.isTimed || exercise.sets.allSatisfy({ $0.cardio == nil }) {
                Button { Task { await editor.appendWarmup(to: exercise) } } label: {
                    Label("Aufwärmsatz hinzufügen", systemImage: "flame")
                        .foregroundStyle(Color.inkSecondary)
                }
                .disabled(editor.saving)
            }
        }
        .listRowBackground(Color.surface)
        .confirmationDialog("\(exercise.displayName) entfernen?", isPresented: $confirmingDelete, titleVisibility: .visible) {
            Button("Entfernen", role: .destructive) { Task { await editor.deleteExercise(exercise) } }
        } message: {
            Text("Alle Sätze dieser Übung werden gelöscht.")
        }
    }

    private var exerciseActions: some View {
        let moves = ExerciseOrder.Move.allCases.filter { editor.canMove(exercise, $0) }
        return Menu {
            if editor.letter(of: exercise) != nil {
                Button("Supersatz auflösen", systemImage: "link.badge.minus") { Task { await editor.unlink(exercise) } }
            } else if editor.canLink(exercise) {
                Button("Mit nächster Übung verbinden", systemImage: "link") { Task { await editor.link(exercise) } }
            }
            if !moves.isEmpty {
                Section {
                    ExerciseMoveButtons(moves: moves) { move in Task { await editor.move(exercise, move) } }
                }
            }
            Button("Übung entfernen", systemImage: "trash", role: .destructive) { confirmingDelete = true }
        } label: {
            Label("Mehr", systemImage: "ellipsis.circle")
                .font(.title3)
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
        }
        .buttonStyle(.borderless)
        .accessibilityValue(exercise.displayName)
        .accessibilityIdentifier("workout.exercise.actions")
        .accessibilityActions {
            ForEach(moves, id: \.self) { move in
                Button(move.title) { Task { await editor.move(exercise, move) } }
            }
        }
        .disabled(editor.saving)
    }
}

private struct EditableSetRow: View {
    let editor: WorkoutEditor
    let exercise: WorkoutExercise
    let set: SetEntry
    @Environment(\.dynamicTypeSize) private var typeSize

    private var label: String { exercise.label(of: set) }
    private var canChangeRole: Bool { exercise.isTimed || set.cardio == nil }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            HStack(spacing: Theme.Space.row) {
                LoggedSetLabel(label: label, warmup: set.warmup)
                Spacer(minLength: 0)
                setActions
            }
            if let effort = LogFormat.effort(set) {
                Text(effort)
                    .font(.subheadline.monospacedDigit())
                    .foregroundStyle(Color.inkSecondary)
            }
            if exercise.isTimed, let seconds = set.durationS {
                controls {
                    SetStepper(
                        value: HoldFormat.duration(seconds), label: String(localized: "Zeit \(label)"),
                        selection: hold(seconds), range: HoldFormat.range, step: HoldFormat.step
                    )
                }
            } else if let interval = set.cardio {
                cardioControls(interval)
            } else {
                controls {
                    SetStepper(
                        value: String(localized: "\(set.reps) WH"), label: label,
                        selection: reps, range: 1...100
                    )
                }
            }
        }
        .padding(.bottom, Theme.Space.row)
        .listRowInsets(.vertical, Theme.Space.unit)
        .swipeActions(edge: .leading) {
            if canChangeRole { roleButton.tint(Color.inkSecondary) }
        }
        .swipeActions {
            deleteButton
        }
    }

    private func controls(@ViewBuilder stepper: () -> some View) -> some View {
        let layout = typeSize >= .xxLarge
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.row))
            : AnyLayout(HStackLayout(spacing: Theme.Space.cardGap))
        return layout {
            stepper().disabled(editor.saving)
            SetWeightField(editor: editor, set: set, label: label, timed: exercise.isTimed && set.durationS != nil)
        }
    }

    @ViewBuilder
    private func cardioControls(_ interval: CardioInterval) -> some View {
        SetStepper(
            value: CardioFormat.duration(interval.durationS), label: String(localized: "Dauer \(label)"),
            selection: Binding(get: { interval.durationS }, set: { next in
                Task { await editor.setCardioDuration(next, of: set) }
            }), range: CardioInterval.durationRange, step: CardioInterval.step
        )
        .disabled(editor.saving)
        SetStepper(
            value: interval.level.map(CardioFormat.level) ?? (String(localized: "Stufe") + " –"),
            label: String(localized: "Stufe \(label)"),
            selection: Binding(get: { interval.level ?? 0 }, set: { next in
                Task { await editor.setCardioLevel(next, of: set) }
            }), range: CardioInterval.levelRange
        )
        .disabled(editor.saving)
        if let distance = interval.distanceM {
            Text(CardioFormat.distance(distance))
                .font(.subheadline.monospacedDigit())
                .foregroundStyle(Color.inkSecondary)
        }
    }

    private var reps: Binding<Int> {
        Binding(get: { set.reps }, set: { next in Task { await editor.setReps(next, of: set) } })
    }

    private func hold(_ seconds: Int) -> Binding<Int> {
        Binding(get: { seconds }, set: { next in Task { await editor.setHold(next, of: set) } })
    }

    private var setActions: some View {
        Menu {
            EffortOptions(set: set) { change in Task { await editor.setEffort(change, of: set) } }
            if canChangeRole { roleButton }
            deleteButton
        } label: {
            Label("Satzeinstellungen", systemImage: "ellipsis")
                .labelStyle(.iconOnly)
                .frame(minWidth: 44, minHeight: 44)
        }
        .buttonStyle(.borderless)
        .foregroundStyle(Color.inkSecondary)
        .accessibilityValue(label)
        .accessibilityIdentifier("workout.set.actions")
        .disabled(editor.saving)
    }

    private var roleButton: some View {
        Button(set.warmup ? "Als Arbeitssatz" : "Als Aufwärmsatz", systemImage: set.warmup ? "dumbbell" : "flame") {
            Task { await editor.toggleWarmup(set, timed: exercise.isTimed) }
        }
        .disabled(editor.saving)
    }

    private var deleteButton: some View {
        Button("Löschen", role: .destructive) { Task { await editor.deleteSet(set) } }
            .disabled(editor.saving)
    }
}

private struct SetStepper: View {
    let value: String
    let label: String
    let selection: Binding<Int>
    let range: ClosedRange<Int>
    var step = 1
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Theme.Space.unit))
            : AnyLayout(HStackLayout(spacing: Theme.Space.row))
        layout {
            Text(value)
                .font(.headline.monospacedDigit())
                .foregroundStyle(Color.ink)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityHidden(true)
            if !typeSize.isAccessibilitySize { Spacer(minLength: 0) }
            Stepper(label, value: selection, in: range, step: step)
                .labelsHidden()
                .accessibilityLabel(label)
                .accessibilityValue(value)
        }
    }
}

private struct SetWeightField: View {
    let editor: WorkoutEditor
    let set: SetEntry
    let label: String
    let timed: Bool
    @State private var text = ""
    @FocusState private var focused: Bool
    @Environment(\.dynamicTypeSize) private var typeSize
    @ScaledMetric(relativeTo: .body) private var fieldWidth = 110

    var body: some View {
        HStack(spacing: Theme.Space.unit) {
            TextField("0", text: $text)
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .font(.headline.monospacedDigit())
                .focused($focused)
                .foregroundStyle(WeightInput.parse(text) == .invalid ? Color.danger : Color.ink)
                .accessibilityLabel("Gewicht \(label) in Kilogramm")
                .onSubmit { focused = false }
            Text("kg")
                .font(.subheadline)
                .foregroundStyle(Color.inkSecondary)
                .fixedSize()
                .accessibilityHidden(true)
        }
        .padding(.horizontal, Theme.Space.row)
        .padding(.vertical, Theme.Space.unit)
        .frame(width: typeSize >= .xxLarge ? nil : fieldWidth)
        .frame(minHeight: 44)
        .background(Color.paper, in: RoundedRectangle(cornerRadius: Theme.Radius.control))
        .onAppear { text = WeightInput.text(for: set.weightKg) }
        .onChange(of: set.weightKg) { _, weight in
            if !focused { text = WeightInput.text(for: weight) }
        }
        .onChange(of: focused) { _, isFocused in
            if !isFocused { commit() }
        }
        .onDisappear {
            if focused { commit() }
        }
    }

    private func commit() {
        let weight: Double
        switch WeightInput.parse(text) {
        case .empty: weight = 0
        case .value(let value): weight = value
        case .invalid:
            text = WeightInput.text(for: set.weightKg)
            return
        }
        Task {
            if timed {
                await editor.setHoldWeight(weight, of: set)
            } else {
                await editor.setWeight(weight, of: set)
            }
        }
    }
}

private struct EffortOptions: View {
    let set: SetEntry
    let change: (SetEffortChange) -> Void

    var body: some View {
        Picker("Satztyp", selection: Binding(get: { set.setType }, set: { change(.type($0)) })) {
            ForEach(SetType.allCases, id: \.self) { type in
                Text(type.title).tag(type)
            }
        }
        .pickerStyle(.menu)
        Picker(selection: Binding(get: { set.rpe }, set: { change(.rpe($0)) })) {
            Text("Zurücksetzen").tag(Double?.none)
            ForEach(Array(stride(from: 10.0, through: 1.0, by: -0.5)), id: \.self) { value in
                Text(value, format: .number.precision(.fractionLength(0...1))).tag(value)
            }
        } label: {
            Text(verbatim: "RPE")
        }
        .pickerStyle(.menu)
        Picker(selection: Binding(get: { set.rir }, set: { change(.rir($0)) })) {
            Text("Zurücksetzen").tag(Int?.none)
            ForEach(0...10, id: \.self) { value in
                Text(value, format: .number).tag(value)
            }
        } label: {
            Text(verbatim: "RIR")
        }
        .pickerStyle(.menu)
    }
}
