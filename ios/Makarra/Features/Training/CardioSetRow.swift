import SwiftUI

/// A cardio set in the live workout: "5:00 · Stufe 3", a duration stepper in half minutes, a
/// level stepper, and the check that starts the countdown over the duration.
struct CardioSetRow: View {
    let training: TrainingModel
    let exerciseID: UUID
    let set: WorkoutDraft.DraftSet
    let interval: CardioInterval
    let number: Int

    var body: some View {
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
                .disabled(set.done)
            }
            Spacer(minLength: 0)
            Button {
                Task { await training.toggleSet(exerciseID: exerciseID, setID: set.id) }
            } label: {
                Image(systemName: set.done ? "checkmark.circle.fill" : "play.circle")
                    .font(.title2)
                    .foregroundStyle(set.done ? Color.rad : Color.inkTertiary)
                    .frame(minWidth: 44, minHeight: 44)
            }
            .buttonStyle(.borderless)
            .accessibilityLabel(set.done ? "Intervall \(number) erledigt" : "Intervall \(number) starten")
        }
        .listRowBackground(set.done ? Color.radSoft : Color.surface)
        .sensoryFeedback(.success, trigger: set.done) { _, done in done }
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
