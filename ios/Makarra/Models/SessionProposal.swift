import Foundation

/// One exercise of `GET /api/session-proposal` (issue #285): the exercise, the tapped muscles it
/// trains, and when the user last trained it.
struct SessionProposalItem: Decodable, Sendable, Equatable, Identifiable {
    let exercise: Exercise
    let matchedMuscles: [Muscle]
    let lastUsedOn: CalendarDate?

    var id: String { exercise.id }

    init(exercise: Exercise, matchedMuscles: [Muscle] = [], lastUsedOn: CalendarDate? = nil) {
        self.exercise = exercise
        self.matchedMuscles = matchedMuscles
        self.lastUsedOn = lastUsedOn
    }

    private enum CodingKeys: String, CodingKey {
        case exercise
        case matchedMuscles = "matched_muscles"
        case lastUsedOn = "last_used_on"
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        exercise = try container.decode(Exercise.self, forKey: .exercise)
        matchedMuscles = try (container.decodeIfPresent([String].self, forKey: .matchedMuscles) ?? [])
            .compactMap(Muscle.init(rawValue:))
        lastUsedOn = try container.decodeIfPresent(CalendarDate.self, forKey: .lastUsedOn)
    }
}

struct SessionProposals: Decodable, Sendable, Equatable {
    let proposal: [SessionProposalItem]
}
