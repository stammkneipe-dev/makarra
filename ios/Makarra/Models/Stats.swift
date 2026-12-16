import Foundation

struct WeekStat: Codable, Sendable, Equatable {
    let weekStart: CalendarDate
    let weekEnd: CalendarDate
    let strengthSessions: Int
    let bikeSessions: Int
    /// Plain optionals: a Worker before ADR-017 does not send the swim keys.
    let swimSessions: Int?
    let swimMinutes: Int?
    let swimDistanceM: Int?
    let metTarget: Bool

    enum CodingKeys: String, CodingKey {
        case weekStart = "week_start"
        case weekEnd = "week_end"
        case strengthSessions = "strength_sessions"
        case bikeSessions = "bike_sessions"
        case swimSessions = "swim_sessions"
        case swimMinutes = "swim_minutes"
        case swimDistanceM = "swim_distance_m"
        case metTarget = "met_target"
    }
}

struct WeeksResponse: Codable, Sendable, Equatable {
    let target: Int
    let weeks: [WeekStat]
    /// The same window's training days and milestone ladders; a Worker before them sends neither.
    @OrAbsent var days: [TrainingDay] = []
    @OrAbsent var milestones: [Milestone] = []
}

/// One day with training from GET /api/stats/weeks; aggregated over its sessions.
struct TrainingDay: Codable, Sendable, Equatable, Identifiable {
    let performedOn: CalendarDate
    let sessions: Int
    let strengthSessions: Int
    let bikeSessions: Int
    let swimSessions: Int
    let minutes: Int
    let distanceM: Int
    /// 0 rest, 1 to 3 that many sessions, 4 four or more; the Worker's shared intensity rule.
    let level: Int

    var id: CalendarDate { performedOn }

    enum CodingKeys: String, CodingKey {
        case performedOn = "performed_on"
        case sessions
        case strengthSessions = "strength_sessions"
        case bikeSessions = "bike_sessions"
        case swimSessions = "swim_sessions"
        case minutes
        case distanceM = "distance_m"
        case level
    }
}

/// What a milestone counts; a kind from a newer Worker is kept but not drawn.
enum MilestoneKind: Sendable, Equatable, Codable {
    case sessions
    case streak
    case unknown

    init(from decoder: any Decoder) throws {
        switch try decoder.singleValueContainer().decode(String.self) {
        case "sessions": self = .sessions
        case "streak": self = .streak
        default: self = .unknown
        }
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.singleValueContainer()
        switch self {
        case .sessions: try container.encode("sessions")
        case .streak: try container.encode("streak")
        case .unknown: try container.encode("unknown")
        }
    }
}

struct Milestone: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let kind: MilestoneKind
    let threshold: Int
    /// Total sessions or longest streak; the same for every step of one kind.
    let value: Int
    let achieved: Bool
}

struct TrendPoint: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let measuredOn: CalendarDate
    let weightKg: Double
    @Nullable var notes: String?

    enum CodingKeys: String, CodingKey {
        case id
        case measuredOn = "measured_on"
        case weightKg = "weight_kg"
        case notes
    }
}

struct TrendResponse: Codable, Sendable, Equatable {
    let from: CalendarDate
    let to: CalendarDate
    let points: [TrendPoint]
    @Nullable var latest: TrendPoint?
    /// Null with fewer than two points.
    @Nullable var deltaKg: Double?
    @Nullable var windowDeltaKg: Double?
    /// Null with fewer than two distinct dates.
    @Nullable var slopeKgPerWeek: Double?

    enum CodingKeys: String, CodingKey {
        case from
        case to
        case points
        case latest
        case deltaKg = "delta_kg"
        case windowDeltaKg = "window_delta_kg"
        case slopeKgPerWeek = "slope_kg_per_week"
    }
}

struct SetSnapshot: Codable, Sendable, Equatable {
    let weightKg: Double
    let reps: Int
    let performedOn: CalendarDate
    let sessionID: String
    let setNumber: Int
    /// Seconds held on a time set (ADR-016); nil on a rep set and from a Worker before it.
    var durationS: Int? = nil

    enum CodingKeys: String, CodingKey {
        case weightKg = "weight_kg"
        case reps
        case performedOn = "performed_on"
        case sessionID = "session_id"
        case setNumber = "set_number"
        case durationS = "duration_s"
    }
}

/// A `SetSnapshot` plus its Epley estimate, `weight_kg * (1 + reps / 30)` rounded to 2 decimals.
struct EpleySnapshot: Codable, Sendable, Equatable {
    let set: SetSnapshot
    let epley1RM: Double

    private enum CodingKeys: String, CodingKey {
        case epley1RM = "epley_1rm"
    }

    init(set: SetSnapshot, epley1RM: Double) {
        self.set = set
        self.epley1RM = epley1RM
    }

    init(from decoder: any Decoder) throws {
        set = try SetSnapshot(from: decoder)
        epley1RM = try decoder.container(keyedBy: CodingKeys.self).decode(Double.self, forKey: .epley1RM)
    }

    func encode(to encoder: any Encoder) throws {
        try set.encode(to: encoder)
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(epley1RM, forKey: .epley1RM)
    }
}

struct PersonalBest: Codable, Sendable, Equatable {
    let exerciseID: String
    @Nullable var bestWeight: SetSnapshot?
    @Nullable var bestReps: SetSnapshot?
    @Nullable var bestEpley: EpleySnapshot?
    /// The longest hold of a time exercise (ADR-016); missing from a Worker before it.
    @OrAbsent var bestDuration: SetSnapshot? = nil

    enum CodingKeys: String, CodingKey {
        case exerciseID = "exercise_id"
        case bestWeight = "best_weight"
        case bestReps = "best_reps"
        case bestEpley = "best_epley"
        case bestDuration = "best_duration"
    }
}

/// `Progression`, the suggestion for the next session, as an enum over `kind`.
enum Progression: Codable, Sendable, Equatable {
    struct RepTarget: Codable, Sendable, Equatable {
        let setNumber: Int
        let reps: Int

        enum CodingKeys: String, CodingKey {
            case setNumber = "set_number"
            case reps
        }
    }

    struct PlannedSet: Codable, Sendable, Equatable {
        let setNumber: Int
        let reps: Int
        let weightKg: Double
        /// The next hold of a time exercise, 5 s above the last (ADR-016).
        var durationS: Int? = nil

        enum CodingKeys: String, CodingKey {
            case setNumber = "set_number"
            case reps
            case weightKg = "weight_kg"
            case durationS = "duration_s"
        }
    }

    /// No history: 3 sets of 8, the lifter picks the load.
    case noHistory(sets: Int, reps: Int)
    /// Every set reached 12 reps: same set count, `weightKg` is already the raised load.
    case addWeight(weightKg: Double, reps: Int, sets: Int)
    /// Same weight, at least one set below 12 reps.
    case addReps(weightKg: Double, targets: [RepTarget])
    /// Mixed weights: copy the latest sets. On a time exercise each set holds 5 s longer.
    case `repeat`(sets: [PlannedSet])

    enum Kind: String, Codable, Sendable, CaseIterable {
        case noHistory = "no_history"
        case addWeight = "add_weight"
        case addReps = "add_reps"
        case `repeat`
    }

    var kind: Kind {
        switch self {
        case .noHistory: .noHistory
        case .addWeight: .addWeight
        case .addReps: .addReps
        case .repeat: .repeat
        }
    }

    private enum CodingKeys: String, CodingKey {
        case kind
        case sets
        case reps
        case weightKg = "weight_kg"
        case targets
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        switch try container.decode(Kind.self, forKey: .kind) {
        case .noHistory:
            self = .noHistory(
                sets: try container.decode(Int.self, forKey: .sets),
                reps: try container.decode(Int.self, forKey: .reps))
        case .addWeight:
            self = .addWeight(
                weightKg: try container.decode(Double.self, forKey: .weightKg),
                reps: try container.decode(Int.self, forKey: .reps),
                sets: try container.decode(Int.self, forKey: .sets))
        case .addReps:
            self = .addReps(
                weightKg: try container.decode(Double.self, forKey: .weightKg),
                targets: try container.decode([RepTarget].self, forKey: .targets))
        case .repeat:
            self = .repeat(sets: try container.decode([PlannedSet].self, forKey: .sets))
        }
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(kind, forKey: .kind)
        switch self {
        case .noHistory(let sets, let reps):
            try container.encode(sets, forKey: .sets)
            try container.encode(reps, forKey: .reps)
        case .addWeight(let weightKg, let reps, let sets):
            try container.encode(weightKg, forKey: .weightKg)
            try container.encode(reps, forKey: .reps)
            try container.encode(sets, forKey: .sets)
        case .addReps(let weightKg, let targets):
            try container.encode(weightKg, forKey: .weightKg)
            try container.encode(targets, forKey: .targets)
        case .repeat(let sets):
            try container.encode(sets, forKey: .sets)
        }
    }
}

/// `GET /api/exercises/:id/progression`.
struct ProgressionResponse: Codable, Sendable, Equatable {
    let exerciseID: String
    let suggestion: Progression

    enum CodingKeys: String, CodingKey {
        case exerciseID = "exercise_id"
        case suggestion
    }
}

/// The best Epley estimate of one session and the set it came from.
struct E1rmEstimate: Codable, Sendable, Equatable {
    let e1rmKg: Double
    let setNumber: Int
    let reps: Int
    let weightKg: Double

    enum CodingKeys: String, CodingKey {
        case e1rmKg = "e1rm_kg"
        case setNumber = "set_number"
        case reps
        case weightKg = "weight_kg"
    }
}

/// `GET /api/exercises/:id/history`, newest first.
struct ExerciseHistory: Codable, Sendable, Equatable {
    struct Entry: Codable, Sendable, Equatable {
        let sessionID: String
        let performedOn: CalendarDate
        @OrAbsent var warmupSets: [SetEntry] = []
        /// Work sets only.
        let sets: [SetEntry]
        /// Nil without an estimable set or from a Worker before ADR-011.
        var e1rm: E1rmEstimate? = nil

        enum CodingKeys: String, CodingKey {
            case sessionID = "session_id"
            case performedOn = "performed_on"
            case warmupSets = "warmup_sets"
            case sets
            case e1rm
        }
    }

    let exercise: Exercise
    let entries: [Entry]
}
