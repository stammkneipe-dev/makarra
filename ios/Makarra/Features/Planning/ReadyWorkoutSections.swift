import SwiftUI

/// "Fertige Trainings" in "Training planen" (ADR-037): one section per category, only the ones
/// the user's equipment allows. A tap plans it for today and offers to start it.
struct ReadyWorkoutSections: View {
    let workouts: [ReadyWorkout]
    let equipment: EquipmentChoice
    let busy: Bool
    let start: (ReadyWorkout) -> Void

    var body: some View {
        let fitting = workouts.filter { equipment.fits($0.requires) }
        ForEach(CategorySections.group(fitting, by: \.section)) { section in
            Section {
                ForEach(section.items) { workout in
                    Button { start(workout) } label: { ReadyWorkoutRow(workout: workout) }
                        .disabled(busy)
                        .accessibilityHint("Plant es für heute")
                }
            } header: {
                Text("Fertige Trainings · \(section.category.label)")
            }
            .listRowBackground(Color.surface)
        }
    }
}

private struct ReadyWorkoutRow: View {
    let workout: ReadyWorkout

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(workout.shownTitle)
                .typeRole(.body)
                .foregroundStyle(Color.ink)
            Text(caption)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
                .lineLimit(2)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }

    private var caption: String {
        var parts: [String] = []
        if let minutes = workout.estimatedMinutes { parts.append(ProgramFormat.minutes(minutes)) }
        parts.append(ProgramFormat.requires(workout.requires))
        parts.append(workout.exercises.map(\.displayName).joined(separator: ", "))
        return parts.joined(separator: " · ")
    }
}
