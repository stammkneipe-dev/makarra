import SwiftUI

/// Date and notes of a workout in edit mode. The date saves on pick, the notes when the field
/// loses focus or on return.
struct WorkoutMetaSection: View {
    let editor: WorkoutEditor
    @State private var notes = ""
    @FocusState private var notesFocused: Bool

    var body: some View {
        Section {
            if let latest = editor.today?.noon() {
                DatePicker("Datum", selection: date, in: ...latest, displayedComponents: .date)
            }
            TextField("Notizen", text: $notes, axis: .vertical)
                .focused($notesFocused)
                .onSubmit { save() }
        }
        .listRowBackground(Color.surface)
        .disabled(editor.saving)
        .onAppear { notes = editor.notes ?? "" }
        .onChange(of: notesFocused) { _, focused in
            if !focused { save() }
        }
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

/// One exercise in edit mode: reps and weight per set, swipe to delete a set, add a set, remove
/// the exercise.
struct EditableExerciseSection: View {
    let editor: WorkoutEditor
    let exercise: WorkoutExercise
    @State private var confirmingDelete = false

    var body: some View {
        Section {
            ForEach(exercise.allSets) { set in
                Group {
                    if exercise.isTimed, let seconds = set.durationS {
                        EditableHoldRow(editor: editor, set: set, seconds: seconds, label: exercise.label(of: set))
                            .swipeActions(edge: .leading) { roleButton(set) }
                    } else if let interval = set.cardio {
                        EditableCardioRow(editor: editor, set: set, interval: interval, label: exercise.label(of: set))
                    } else {
                        EditableSetRow(editor: editor, set: set, label: exercise.label(of: set))
                            .swipeActions(edge: .leading) { roleButton(set) }
                            .accessibilityAction(named: set.warmup ? "Als Arbeitssatz" : "Als Aufwärmsatz") {
                                Task { await editor.toggleWarmup(set) }
                            }
                    }
                }
                .swipeActions {
                    Button("Löschen", role: .destructive) { Task { await editor.deleteSet(set) } }
                }
            }
            Button { Task { await editor.appendSet(to: exercise) } } label: {
                Label("Satz hinzufügen", systemImage: "plus")
            }
            .disabled(editor.saving)
            if exercise.isTimed || exercise.sets.allSatisfy({ $0.cardio == nil }) {
                Button { Task { await editor.appendWarmup(to: exercise) } } label: {
                    Label("Aufwärmsatz hinzufügen", systemImage: "flame")
                }
                .disabled(editor.saving)
            }
        } header: {
            HStack {
                SupersetTitle(name: exercise.displayName, letter: editor.letter(of: exercise), partners: [])
                Spacer()
                SupersetMenu(editor: editor, exercise: exercise)
                MoveMenu(editor: editor, exercise: exercise)
                Button("Übung entfernen", systemImage: "trash", role: .destructive) { confirmingDelete = true }
                    .labelStyle(.iconOnly)
                    .buttonStyle(.borderless)
                    .frame(minWidth: 44, minHeight: 44)
            }
        }
        .listRowBackground(Color.surface)
        .confirmationDialog("\(exercise.displayName) entfernen?", isPresented: $confirmingDelete, titleVisibility: .visible) {
            Button("Entfernen", role: .destructive) { Task { await editor.deleteExercise(exercise) } }
        } message: {
            Text("Alle Sätze dieser Übung werden gelöscht.")
        }
    }
}

/// "An den Anfang", "Nach oben", "Nach unten" in a logged workout's edit mode (issue #92).
private struct MoveMenu: View {
    let editor: WorkoutEditor
    let exercise: WorkoutExercise

    private var moves: [ExerciseOrder.Move] { ExerciseOrder.Move.allCases.filter { editor.canMove(exercise, $0) } }

    var body: some View {
        if !moves.isEmpty {
            Menu {
                ExerciseMoveButtons(moves: moves) { move in Task { await editor.move(exercise, move) } }
            } label: {
                Label("\(exercise.displayName) verschieben", systemImage: "arrow.up.arrow.down")
                    .labelStyle(.iconOnly)
                    .frame(minWidth: 44, minHeight: 44)
            }
            .buttonStyle(.borderless)
            .disabled(editor.saving)
            .accessibilityActions {
                ForEach(moves, id: \.self) { move in
                    Button(move.title) { Task { await editor.move(exercise, move) } }
                }
            }
        }
    }
}

/// "Mit nächster Übung verbinden" or "Supersatz auflösen" in a logged workout's edit mode (ADR-012).
private struct SupersetMenu: View {
    let editor: WorkoutEditor
    let exercise: WorkoutExercise

    var body: some View {
        if editor.letter(of: exercise) != nil {
            Button("Supersatz auflösen", systemImage: "link.badge.minus") { Task { await editor.unlink(exercise) } }
                .labelStyle(.iconOnly)
                .buttonStyle(.borderless)
                .frame(minWidth: 44, minHeight: 44)
                .disabled(editor.saving)
        } else if editor.canLink(exercise) {
            Button("Mit nächster Übung verbinden", systemImage: "link") { Task { await editor.link(exercise) } }
                .labelStyle(.iconOnly)
                .buttonStyle(.borderless)
                .frame(minWidth: 44, minHeight: 44)
                .disabled(editor.saving)
        }
    }
}

extension EditableExerciseSection {
    private func roleButton(_ set: SetEntry) -> some View {
        Button(set.warmup ? "Als Arbeitssatz" : "Als Aufwärmsatz", systemImage: set.warmup ? "dumbbell" : "flame") {
            Task { await editor.toggleWarmup(set, timed: exercise.isTimed) }
        }
        .tint(Color.inkSecondary)
    }
}

/// Reps save on every stepper tap; the weight saves when the field loses focus or on return, so
/// typing "62,5" is one request and not four.
private struct EditableSetRow: View {
    let editor: WorkoutEditor
    let set: SetEntry
    let label: String
    @State private var text = ""
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: Theme.Space.cardGap) {
            Text(label)
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
            Stepper(value: reps, in: 1...100) {
                Text("\(set.reps) WH")
                    .typeRole(.body)
                    .monospacedDigit()
            }
            .disabled(editor.saving)
            HStack(spacing: Theme.Space.unit) {
                TextField("0", text: $text)
                    .keyboardType(.decimalPad)
                    .multilineTextAlignment(.trailing)
                    .monospacedDigit()
                    .focused($focused)
                    .frame(minWidth: 40)
                    .foregroundStyle(WeightInput.parse(text) == .invalid ? Color.danger : Color.ink)
                    .accessibilityLabel("Gewicht \(label) in Kilogramm")
                    .onSubmit { commit() }
                Text("kg")
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                    .accessibilityHidden(true)
            }
            .frame(width: 76)
        }
        .onAppear { text = WeightInput.text(for: set.weightKg) }
        .onChange(of: set.weightKg) { _, weight in
            if !focused { text = WeightInput.text(for: weight) }
        }
        .onChange(of: focused) { _, isFocused in
            if !isFocused { commit() }
        }
    }

    private var reps: Binding<Int> {
        Binding(get: { set.reps }, set: { next in Task { await editor.setReps(next, of: set) } })
    }

    /// An empty field is bodyweight, as in the live workout; an invalid one snaps back.
    private func commit() {
        switch WeightInput.parse(text) {
        case .empty: Task { await editor.setWeight(0, of: set) }
        case .value(let weight): Task { await editor.setWeight(weight, of: set) }
        case .invalid: text = WeightInput.text(for: set.weightKg)
        }
    }
}

/// A cardio set in edit mode: duration in half minutes and level, each saved on every tap.
private struct EditableCardioRow: View {
    let editor: WorkoutEditor
    let set: SetEntry
    let interval: CardioInterval
    let label: String

    var body: some View {
        HStack(spacing: Theme.Space.cardGap) {
            Text(label)
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
            Text(CardioFormat.interval(interval))
                .typeRole(.body)
                .monospacedDigit()
            Spacer(minLength: 0)
            Stepper("Dauer", value: duration, in: CardioInterval.durationRange, step: CardioInterval.step)
                .labelsHidden()
                .accessibilityLabel("Dauer \(label)")
                .accessibilityValue(CardioFormat.duration(interval.durationS))
            Stepper("Stufe", value: level, in: CardioInterval.levelRange)
                .labelsHidden()
                .accessibilityLabel("Stufe \(label)")
                .accessibilityValue(interval.level.map(CardioFormat.level) ?? "keine")
        }
        .disabled(editor.saving)
    }

    private var duration: Binding<Int> {
        Binding(get: { interval.durationS }, set: { next in
            var changed = interval
            changed.durationS = next
            Task { await editor.setInterval(changed, of: set) }
        })
    }

    private var level: Binding<Int> {
        Binding(get: { interval.level ?? 0 }, set: { next in
            var changed = interval
            changed.level = next
            Task { await editor.setInterval(changed, of: set) }
        })
    }
}

/// A time set in edit mode (ADR-016): seconds in 5 s steps, saved on every tap, and the weight,
/// saved when the field loses focus.
private struct EditableHoldRow: View {
    let editor: WorkoutEditor
    let set: SetEntry
    let seconds: Int
    let label: String
    @State private var text = ""
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: Theme.Space.cardGap) {
            Text(label)
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
            Stepper(value: hold, in: HoldFormat.range, step: HoldFormat.step) {
                Text(HoldFormat.duration(seconds))
                    .typeRole(.body)
                    .monospacedDigit()
            }
            .accessibilityLabel("Zeit \(label)")
            .accessibilityValue(HoldFormat.duration(seconds))
            HStack(spacing: Theme.Space.unit) {
                TextField("0", text: $text)
                    .keyboardType(.decimalPad)
                    .multilineTextAlignment(.trailing)
                    .monospacedDigit()
                    .focused($focused)
                    .frame(minWidth: 40)
                    .accessibilityLabel("Gewicht \(label) in Kilogramm")
                    .onSubmit { commit() }
                Text("kg")
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
                    .accessibilityHidden(true)
            }
            .frame(width: 76)
        }
        .disabled(editor.saving)
        .onAppear { text = WeightInput.text(for: set.weightKg) }
        .onChange(of: focused) { _, isFocused in
            if !isFocused { commit() }
        }
    }

    private var hold: Binding<Int> {
        Binding(get: { seconds }, set: { next in Task { await editor.setHold(next, of: set) } })
    }

    private func commit() {
        switch WeightInput.parse(text) {
        case .empty: Task { await editor.setHoldWeight(0, of: set) }
        case .value(let weight): Task { await editor.setHoldWeight(weight, of: set) }
        case .invalid: text = WeightInput.text(for: set.weightKg)
        }
    }
}
