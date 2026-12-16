import SwiftUI

/// A cardio set in the live workout: "5:00 · Stufe 3", a target stepper in half minutes, a level
/// stepper, and Start/Stopp. The stopwatch counts up, gongs at the target, and Stopp writes the
/// real duration (issue #93).
struct CardioSetRow: View {
    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    let interval: CardioInterval
    let number: Int
    /// Set while the bar acts on this interval: "Als Nächstes" or "Läuft" (#310).
    let status: SetHighlight.Status?

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            if let status { SetStatusHint(status: status, tint: Color.radInk) }
            line
        }
        .listRowBackground(rowBackground)
        .sensoryFeedback(.success, trigger: set.done) { _, done in done }
    }

    /// Paper for a done set, the soft rad only for the interval the bar acts on.
    private var rowBackground: Color {
        status == nil || set.done ? Color.surface : Color.radSoft
    }

    private var line: some View {
        HStack(spacing: Theme.Space.cardGap) {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(CardioFormat.interval(interval))
                    .typeRole(.body)
                    .monospacedDigit()
                HStack(spacing: Theme.Space.cardGap) {
                    Stepper("Dauer", value: duration, in: CardioInterval.durationRange, step: CardioInterval.step)
                        .labelsHidden()
                        .accessibilityLabel("Dauer")
                        .accessibilityValue(CardioFormat.duration(interval.durationS))
                    Stepper("Stufe", value: level, in: CardioInterval.levelRange)
                        .labelsHidden()
                        .accessibilityLabel("Stufe")
                        .accessibilityValue(interval.level.map(CardioFormat.level) ?? "keine")
                }
                .disabled(set.done || training.draft?.stopwatch?.setID == set.id)
            }
            Spacer(minLength: 0)
            StopwatchButton(training: training, exerciseID: exerciseID, set: set, label: String(localized: "Intervall \(number)"), tint: Color.radInk)
        }
    }

    private var duration: Binding<Int> {
        Binding(get: { interval.durationS }, set: { next in
            var changed = interval
            changed.durationS = next
            training.setInterval(changed, exerciseID: exerciseID, setID: set.id)
        })
    }

    /// A set without a level starts the stepper at 0; the first tap gives it one.
    private var level: Binding<Int> {
        Binding(get: { interval.level ?? 0 }, set: { next in
            var changed = interval
            changed.level = next
            training.setInterval(changed, exerciseID: exerciseID, setID: set.id)
        })
    }
}
