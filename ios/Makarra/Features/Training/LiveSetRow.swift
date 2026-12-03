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

    var body: some View {
        HStack(spacing: Theme.Space.cardGap) {
            // A warm-up shows the flame and its number, so the reps keep their room; VoiceOver reads the full label.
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
            .accessibilityLabel(set.done ? "\(label) erledigt" : "\(label) erledigen")
        }
        .swipeActions(edge: .leading) { roleButton }
        .contextMenu { roleButton }
        .accessibilityAction(named: set.isWarmup ? "Als Arbeitssatz" : "Als Aufwärmsatz") {
            training.toggleWarmup(exerciseID: exerciseID, setID: set.id)
        }
        .listRowBackground(set.done ? Color.kraftSoft : Color.surface)
        .sensoryFeedback(.success, trigger: set.done) { _, done in done }
    }

    private var roleButton: some View {
        Button(set.isWarmup ? "Als Arbeitssatz" : "Als Aufwärmsatz", systemImage: set.isWarmup ? "dumbbell" : "flame") {
            training.toggleWarmup(exerciseID: exerciseID, setID: set.id)
        }
        .tint(Color.inkSecondary)
    }

    private var reps: Binding<Int> {
        Binding(get: { set.reps }, set: { training.setReps($0, exerciseID: exerciseID, setID: set.id) })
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
