import Foundation

// `Program` and `ProgramRun` from openapi.json (ADR-010). UI name "Trainingsplan". A program is a
// fixed number of sessions; a run counts them and carries the target weight per exercise.

enum ProgramEquipment: String, Codable, Sendable {
    case gym
    case dumbbells
    /// Bodyweight only (ADR-037). An app before it skips these programs.
    case home
}

/// Server-extensible like the exercise kind; an unknown value never fails the program.
enum ProgramExperience: Sendable, Equatable, Codable {
    case beginner
    case intermediate
    case unknown

    init(from decoder: any Decoder) throws {
        switch try decoder.singleValueContainer().decode(String.self) {
        case "beginner": self = .beginner
        case "intermediate": self = .intermediate
        default: self = .unknown
        }
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.singleValueContainer()
        switch self {
        case .beginner: try container.encode("beginner")
        case .intermediate: try container.encode("intermediate")
        case .unknown: try container.encode("unknown")
        }
    }
}

/// How the target of one exercise moves after a session. An unknown kind keeps the program readable.
enum ProgressionRule: Sendable, Equatable, Codable {
    case none
    case linear(incrementKg: Double, deloadAfter: Int, deloadPercent: Int)
    case double(repMin: Int, repMax: Int, incrementKg: Double, deloadAfter: Int, deloadPercent: Int)
    case unknown

    private enum CodingKeys: String, CodingKey {
        case kind
        case incrementKg = "increment_kg"
        case deloadAfter = "deload_after"
        case deloadPercent = "deload_percent"
        case repMin = "rep_min"
        case repMax = "rep_max"
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        switch try container.decode(String.self, forKey: .kind) {
        case "none":
            self = .none
        case "linear":
            self = .linear(
                incrementKg: try container.decode(Double.self, forKey: .incrementKg),
                deloadAfter: try container.decode(Int.self, forKey: .deloadAfter),
                deloadPercent: try container.decode(Int.self, forKey: .deloadPercent))
        case "double":
            self = .double(
                repMin: try container.decode(Int.self, forKey: .repMin),
                repMax: try container.decode(Int.self, forKey: .repMax),
                incrementKg: try container.decode(Double.self, forKey: .incrementKg),
                deloadAfter: try container.decode(Int.self, forKey: .deloadAfter),
                deloadPercent: try container.decode(Int.self, forKey: .deloadPercent))
        default:
            self = .unknown
        }
    }

    /// `unknown` writes `none`: the app never sends a rule it cannot read.
    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .none, .unknown:
            try container.encode("none", forKey: .kind)
        case .linear(let incrementKg, let deloadAfter, let deloadPercent):
            try container.encode("linear", forKey: .kind)
            try container.encode(incrementKg, forKey: .incrementKg)
            try container.encode(deloadAfter, forKey: .deloadAfter)
            try container.encode(deloadPercent, forKey: .deloadPercent)
        case .double(let repMin, let repMax, let incrementKg, let deloadAfter, let deloadPercent):
            try container.encode("double", forKey: .kind)
            try container.encode(repMin, forKey: .repMin)
            try container.encode(repMax, forKey: .repMax)
            try container.encode(incrementKg, forKey: .incrementKg)
            try container.encode(deloadAfter, forKey: .deloadAfter)
            try container.encode(deloadPercent, forKey: .deloadPercent)
        }
    }
}

struct ProgramExercise: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let exerciseID: String
    let exerciseName: String
    @Nullable var exerciseNameDE: String?
    /// The name in the app language (ADR-019); nil from a Worker that predates it.
    var exerciseDisplayName: String? = nil
    let position: Int
    let sets: Int
    let reps: Int
    let restSeconds: Int
    @Nullable var durationS: Int?
    @Nullable var distanceM: Int?
    @Nullable var level: Int?
    let main: Bool
    let progression: ProgressionRule
    @Nullable var notes: String?

    enum CodingKeys: String, CodingKey {
        case id
        case exerciseID = "exercise_id"
        case exerciseName = "exercise_name"
        case exerciseNameDE = "exercise_name_de"
        case exerciseDisplayName = "exercise_display_name"
        case position
        case sets
        case reps
        case restSeconds = "rest_seconds"
        case durationS = "duration_s"
        case distanceM = "distance_m"
        case level
        case main
        case progression
        case notes
    }

    var displayName: String { ExerciseName.shown(display: exerciseDisplayName, german: exerciseNameDE, english: exerciseName) }
}

struct ProgramWorkout: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let position: Int
    let title: String
    /// The title in the app language (ADR-019); nil from a Worker that predates it.
    var displayTitle: String? = nil
    /// Rough length of one session (ADR-037); nil from a Worker that predates it.
    @OrAbsent var estimatedMinutes: Int? = nil
    let exercises: [ProgramExercise]

    enum CodingKeys: String, CodingKey {
        case id
        case position
        case title
        case displayTitle = "display_title"
        case estimatedMinutes = "estimated_minutes"
        case exercises
    }

    var shownTitle: String { displayTitle ?? title }
}

struct Program: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let builtin: Bool
    @Nullable var clientRequestID: String?
    let title: String
    @Nullable var description: String?
    /// Title and description in the app language (ADR-019); nil from a Worker that predates them.
    var displayTitle: String? = nil
    var displayDescription: String? = nil
    let experience: ProgramExperience
    let equipment: ProgramEquipment
    let sessionsPerWeek: Int
    let weeks: Int
    @Nullable var deloadWeek: Int?
    let deloadLoadPercent: Int
    @Nullable var nextProgramID: String?
    /// ADR-037; absent from a Worker that predates it. Unknown ids are ignored.
    @OrAbsent var categoriesRaw: [String] = []
    /// Equipment beyond bodyweight (ADR-037); nil from a Worker that predates it, which filters nothing.
    @OrAbsent var requiresRaw: [String]? = nil
    let workouts: [ProgramWorkout]
    let createdAt: Date
    let updatedAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case builtin
        case clientRequestID = "client_request_id"
        case title
        case description
        case displayTitle = "display_title"
        case displayDescription = "display_description"
        case experience
        case equipment
        case sessionsPerWeek = "sessions_per_week"
        case weeks
        case deloadWeek = "deload_week"
        case deloadLoadPercent = "deload_load_percent"
        case nextProgramID = "next_program_id"
        case categoriesRaw = "categories"
        case requiresRaw = "requires"
        case workouts
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }

    var sessionsTotal: Int { sessionsPerWeek * weeks }

    var shownTitle: String { displayTitle ?? title }
    var shownDescription: String? { displayDescription ?? description }

    /// The first known category, else the one `equipment` implies (a Worker before ADR-037).
    var section: WorkoutCategory {
        WorkoutCategory.known(categoriesRaw).first ?? WorkoutCategory(equipment)
    }

    var requires: [ExerciseEquipment]? { requiresRaw.map(EquipmentNeed.parse) }

    /// The longest session, so the row never promises less than a workout takes.
    var estimatedMinutes: Int? { workouts.compactMap(\.estimatedMinutes).max() }

    /// Each exercise once, main lifts first, in the order the workouts use them.
    var mainExercises: [ProgramExercise] {
        var seen: Set<String> = []
        return workouts.flatMap(\.exercises).filter { $0.main && seen.insert($0.exerciseID).inserted }
    }
}

extension Program: TaggedElement {
    typealias Tag = ProgramEquipment
    static var tagKey: String { "equipment" }
}

struct ProgramList: Codable, Sendable, Equatable {
    let programs: [Program]

    enum CodingKeys: String, CodingKey {
        case programs
    }

    init(programs: [Program]) {
        self.programs = programs
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        programs = try container.decode(KnownElements<Program>.self, forKey: .programs).elements
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(programs, forKey: .programs)
    }
}

enum ProgramRunStatus: Sendable, Equatable, Codable {
    case active
    case completed
    case ended
    case unknown

    init(from decoder: any Decoder) throws {
        switch try decoder.singleValueContainer().decode(String.self) {
        case "active": self = .active
        case "completed": self = .completed
        case "ended": self = .ended
        default: self = .unknown
        }
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.singleValueContainer()
        switch self {
        case .active: try container.encode("active")
        case .completed: try container.encode("completed")
        case .ended: try container.encode("ended")
        case .unknown: try container.encode("unknown")
        }
    }
}

struct ProgramRunExercise: Codable, Sendable, Equatable, Identifiable {
    let exerciseID: String
    let exerciseName: String
    @Nullable var exerciseNameDE: String?
    /// The name in the app language (ADR-019); nil from a Worker that predates it.
    var exerciseDisplayName: String? = nil
    let sets: Int
    let reps: Int
    let restSeconds: Int
    @Nullable var durationS: Int?
    let main: Bool
    let progression: ProgressionRule
    @Nullable var startWeightKg: Double?
    @Nullable var weightKg: Double?
    @Nullable var lastLiftedKg: Double?
    let failStreak: Int

    enum CodingKeys: String, CodingKey {
        case exerciseID = "exercise_id"
        case exerciseName = "exercise_name"
        case exerciseNameDE = "exercise_name_de"
        case exerciseDisplayName = "exercise_display_name"
        case sets
        case reps
        case restSeconds = "rest_seconds"
        case durationS = "duration_s"
        case main
        case progression
        case startWeightKg = "start_weight_kg"
        case weightKg = "weight_kg"
        case lastLiftedKg = "last_lifted_kg"
        case failStreak = "fail_streak"
    }

    var id: String { exerciseID }
    var displayName: String { ExerciseName.shown(display: exerciseDisplayName, german: exerciseNameDE, english: exerciseName) }
}

/// The session the run counts next, and its open plan if one is already planned.
struct NextProgramWorkout: Codable, Sendable, Equatable {
    let number: Int
    let week: Int
    let workoutTitle: String
    let deload: Bool
    @Nullable var planID: String?
    @Nullable var plannedOn: CalendarDate?

    enum CodingKeys: String, CodingKey {
        case number
        case week
        case workoutTitle = "workout_title"
        case deload
        case planID = "plan_id"
        case plannedOn = "planned_on"
    }
}

struct ProgramLiftResult: Codable, Sendable, Equatable, Identifiable {
    let exerciseID: String
    let exerciseName: String
    @Nullable var exerciseNameDE: String?
    /// The name in the app language (ADR-019); nil from a Worker that predates it.
    var exerciseDisplayName: String? = nil
    @Nullable var startWeightKg: Double?
    @Nullable var lastLiftedKg: Double?
    @Nullable var gainedKg: Double?

    enum CodingKeys: String, CodingKey {
        case exerciseID = "exercise_id"
        case exerciseName = "exercise_name"
        case exerciseNameDE = "exercise_name_de"
        case exerciseDisplayName = "exercise_display_name"
        case startWeightKg = "start_weight_kg"
        case lastLiftedKg = "last_lifted_kg"
        case gainedKg = "gained_kg"
    }

    var id: String { exerciseID }
    var displayName: String { ExerciseName.shown(display: exerciseDisplayName, german: exerciseNameDE, english: exerciseName) }
}

struct ProgramSummary: Codable, Sendable, Equatable {
    let sessionsDone: Int
    let volumeKg: Double
    let lifts: [ProgramLiftResult]

    enum CodingKeys: String, CodingKey {
        case sessionsDone = "sessions_done"
        case volumeKg = "volume_kg"
        case lifts
    }
}

struct ProgramRunWorkout: Codable, Sendable, Equatable {
    let title: String
    let exerciseIDs: [String]

    enum CodingKeys: String, CodingKey {
        case title
        case exerciseIDs = "exercise_ids"
    }
}

struct ProgramRun: Codable, Sendable, Equatable, Identifiable {
    let id: String
    @Nullable var clientRequestID: String?
    @Nullable var programID: String?
    let title: String
    let status: ProgramRunStatus
    let weekdays: [Weekday]
    let progressive: Bool
    let sessionsPerWeek: Int
    let weeks: Int
    @Nullable var deloadWeek: Int?
    let sessionsDone: Int
    let sessionsTotal: Int
    let startedOn: CalendarDate
    @Nullable var finishedOn: CalendarDate?
    @Nullable var next: NextProgramWorkout?
    let workouts: [ProgramRunWorkout]
    let exercises: [ProgramRunExercise]
    @Nullable var summary: ProgramSummary?
    let createdAt: Date
    let updatedAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case clientRequestID = "client_request_id"
        case programID = "program_id"
        case title
        case status
        case weekdays
        case progressive
        case sessionsPerWeek = "sessions_per_week"
        case weeks
        case deloadWeek = "deload_week"
        case sessionsDone = "sessions_done"
        case sessionsTotal = "sessions_total"
        case startedOn = "started_on"
        case finishedOn = "finished_on"
        case next
        case workouts
        case exercises
        case summary
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }

    /// The week of the next session, or the last week once all sessions are done.
    var currentWeek: Int {
        next?.week ?? weeks
    }
}

struct CurrentProgramRun: Codable, Sendable, Equatable {
    @Nullable var run: ProgramRun?
}
