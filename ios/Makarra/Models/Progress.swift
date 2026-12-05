import Foundation

/// The heaviest set of one session: weight and reps, or the longest hold of a time exercise.
struct LiftSummary: Codable, Sendable, Equatable {
    let weightKg: Double
    let reps: Int
    /// Seconds held on a time exercise (ADR-016); nil otherwise and from a Worker before it.
    var durationS: Int? = nil

    enum CodingKeys: String, CodingKey {
        case weightKg = "weight_kg"
        case reps
        case durationS = "duration_s"
    }
}

/// One strength exercise trained inside the window of `GET /api/stats/progression`.
struct ExerciseProgress: Codable, Sendable, Equatable, Identifiable {
    let exerciseID: String
    let exerciseName: String
    @Nullable var exerciseNameDE: String?
    /// The name in the app language (ADR-019); nil from a Worker that predates it.
    var exerciseDisplayName: String? = nil
    let muscleGroup: String
    let lastPerformedOn: CalendarDate
    /// Heaviest set of the latest session; on equal weight the one with more reps.
    let lastBest: LiftSummary
    /// Heaviest set of the earliest session in the window; nil with only one session.
    @Nullable var firstBestInWindow: LiftSummary?
    let sessionsInWindow: Int
    let suggestion: Progression
    /// Best Epley estimate of the latest session; nil without one or from a Worker before ADR-011.
    var lastE1rmKg: Double? = nil

    enum CodingKeys: String, CodingKey {
        case exerciseID = "exercise_id"
        case exerciseName = "exercise_name"
        case exerciseNameDE = "exercise_name_de"
        case exerciseDisplayName = "exercise_display_name"
        case muscleGroup = "muscle_group"
        case lastPerformedOn = "last_performed_on"
        case lastBest = "last_best"
        case firstBestInWindow = "first_best_in_window"
        case sessionsInWindow = "sessions_in_window"
        case suggestion
        case lastE1rmKg = "last_e1rm_kg"
    }

    var id: String { exerciseID }

    var displayName: String { ExerciseName.shown(display: exerciseDisplayName, german: exerciseNameDE, english: exerciseName) }
}

/// Navigation value for the single-exercise detail; equal values share an id, so hashing it suffices.
extension ExerciseProgress: Hashable {
    func hash(into hasher: inout Hasher) {
        hasher.combine(exerciseID)
    }
}

/// `GET /api/stats/progression`, most recently trained first.
struct ProgressionOverview: Codable, Sendable, Equatable {
    let exercises: [ExerciseProgress]
}

extension Endpoint where Response == ProgressionOverview {
    static func progressionOverview(weeks: Int? = nil) -> Self {
        Endpoint(.get, ["api", "stats", "progression"], query: weeks.map { [URLQueryItem(name: "weeks", value: String($0))] } ?? [])
    }
}
