import SwiftUI

/// "Start" and "Stopp" of a time or cardio set (issue #93). While it runs the button shows the
/// stopwatch counting up; a done set shows the check, and a tap opens it again.
struct StopwatchButton: View {
    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    /// "Satz 1" or "Intervall 1", for VoiceOver.
    let label: String
    let tint: Color

    private var running: WorkoutDraft.Stopwatch? {
        training.draft?.stopwatch.flatMap { $0.setID == set.id ? $0 : nil }
    }

    /// Another set's stopwatch runs: this one waits, so only one set is timed at once.
    private var blocked: Bool {
        training.draft?.stopwatch != nil && running == nil && !set.done
    }

    var body: some View {
        Button(action: tap) {
            Group {
                if let running {
                    HStack(spacing: Theme.Space.unit) {
                        Image(systemName: "stop.circle.fill")
                        Text(running.startedAt, style: .timer)
                            .monospacedDigit()
                    }
                    .typeRole(.body)
                } else if set.done {
                    Image(systemName: "checkmark.circle.fill")
                        .font(.title2)
                } else {
                    Label("Start", systemImage: "play.circle")
                        .typeRole(.body)
                }
            }
            .foregroundStyle(set.done || running != nil ? tint : Color.inkSecondary)
            .frame(minWidth: 44, minHeight: 44)
        }
        .buttonStyle(.borderless)
        .disabled(blocked)
        .accessibilityLabel(accessibilityText)
    }

    private var accessibilityText: String {
        if running != nil { return String(localized: "\(label) stoppen") }
        return set.done ? String(localized: "\(label) erledigt") : String(localized: "\(label) starten")
    }

    private func tap() {
        Task {
            if set.done || running != nil {
                await training.toggleSet(exerciseID: exerciseID, setID: set.id)
            } else {
                await training.startStopwatch(exerciseID: exerciseID, setID: set.id)
            }
        }
    }
}

/// A time set in the live workout (ADR-016): the target seconds with a 5 s stepper, an optional
/// weight, and Start/Stopp. Stopp writes the time held and checks the set off.
struct TimeSetRow: View {
    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    let seconds: Int
    let label: String
    let focused: FocusState<UUID?>.Binding

    private var running: Bool { training.draft?.stopwatch?.setID == set.id }

    var body: some View {
        HStack(spacing: Theme.Space.cardGap) {
            Text(label)
                .typeRole(.footnote)
                .foregroundStyle(Color.inkSecondary)
                .lineLimit(1)
                .fixedSize()
            Stepper(value: hold, in: HoldFormat.range, step: HoldFormat.step) {
                Text(HoldFormat.duration(seconds))
                    .typeRole(.body)
                    .monospacedDigit()
            }
            .accessibilityLabel(String(localized: "Zielzeit"))
            .accessibilityValue(HoldFormat.duration(seconds))
            .disabled(set.done || running)
            WeightField(training: training, exerciseID: exerciseID, set: set, focused: focused)
            StopwatchButton(training: training, exerciseID: exerciseID, set: set, label: label, tint: Color.kraftInk)
        }
        .listRowBackground(set.done ? Color.kraftSoft : Color.surface)
        .sensoryFeedback(.success, trigger: set.done) { _, done in done }
    }

    private var hold: Binding<Int> {
        Binding(get: { seconds }, set: { training.setHold($0, exerciseID: exerciseID, setID: set.id) })
    }
}
