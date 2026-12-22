import Foundation

// Shapes from openapi.json, components.schemas. Keys are spelled out instead of
// `.convertFromSnakeCase`, so a renamed field fails to compile against the fixtures, not silently.

/// `strength` and `cardio` go into strength workouts and plans; `bike` is a workout of its own (ADR-005).
enum ExerciseKind: String, Codable, Sendable, CaseIterable {
    case strength
    case bike
    case cardio
}

/// The `type` tag of a workout and the `?type=` filter. Cardio is an exercise kind, not a workout type.
enum WorkoutType: String, Codable, Sendable, CaseIterable {
    case strength
    case bike
    /// ADR-017. Mixed lists carry it only when the request says `include=swim`.
    case swim
}

/// How a strength exercise counts a set (ADR-016): reps, or the seconds held in `duration_s`.
enum ExerciseMeasure: String, Codable, Sendable, CaseIterable {
    case reps
    case time

    /// A value a newer server adds reads as reps, the way an old app sees every set.
    init(raw: String?) {
        self = raw.flatMap(ExerciseMeasure.init(rawValue:)) ?? .reps
    }
}

/// How a work set was performed (issue #288). The server may add values; an old app reads an
/// unknown one as a normal set, the way `ExerciseMeasure` falls back.
enum SetType: String, Codable, Sendable, CaseIterable {
    case normal
    case drop
    case failure
    case restPause = "rest_pause"

    init(raw: String?) {
        self = raw.flatMap(SetType.init(rawValue:)) ?? .normal
    }

    var title: String {
        switch self {
        case .normal: String(localized: "Normal")
        case .drop: String(localized: "Drop")
        case .failure: String(localized: "Failure")
        case .restPause: String(localized: "Rest-Pause")
        }
    }
}

/// One cardio interval: a set of a cardio exercise, or its target in a plan.
struct CardioInterval: Codable, Sendable, Equatable {
    var durationS: Int
    var level: Int?
    var distanceM: Int?

    /// A new cardio entry starts with one five-minute set.
    static let starter = CardioInterval(durationS: 300, level: nil, distanceM: nil)
    /// The duration stepper moves in half minutes; the API allows 1 s to 10 h.
    static let step = 30
    static let durationRange = 30...36_000
    static let levelRange = 0...50
}

/// What every exercise list row carries, with or without the how-to steps (#201): the full
/// `Exercise` and the slimmer `ExerciseSummary` from `GET /api/exercises?fields=summary`.
protocol ExerciseRow: Identifiable, Sendable {
    var id: String { get }
    var userID: String? { get }
    var name: String { get }
    var muscleGroup: String { get }
    var kind: ExerciseKind { get }
    var videoURL: String? { get }
    var nameDE: String? { get }
    var imageCount: Int { get }
    var muscles: ExerciseMuscles { get }
    var equipmentRaw: String? { get }
    var notes: String? { get }
    var archivedAt: Date? { get }
    var measureRaw: String? { get }
    var localizedName: String? { get }
    /// True only when the Worker explicitly marked the exercise gear-free (`equipment_free`).
    var equipmentFree: Bool? { get }
}

extension ExerciseRow {
    var displayName: String { displayName(in: ExerciseName.appLanguage) }

    func displayName(in language: String) -> String {
        ExerciseName.shown(display: localizedName, german: nameDE, english: name, language: language)
    }

    var isOwn: Bool { userID != nil }
    var isArchived: Bool { archivedAt != nil }
    var equipment: ExerciseEquipment? { equipmentRaw.flatMap(ExerciseEquipment.init(rawValue:)) }
    var primaryMuscle: Muscle? { muscles.elements.first { $0.role == .primary }?.muscle }
    var measure: ExerciseMeasure { ExerciseMeasure(raw: measureRaw) }
    /// Only `ExerciseSummary` carries the optional `equipment_free` field; a full exercise or an
    /// older Worker has no explicit gear-free statement.
    var equipmentFree: Bool? { nil }
}

/// `Exercise`. `userID` is nil for global catalog rows.
struct Exercise: Codable, Sendable, Equatable, Identifiable, ExerciseRow {
    let id: String
    @Nullable var userID: String?
    let name: String
    let muscleGroup: String
    let kind: ExerciseKind
    @Nullable var videoURL: String?
    /// German catalog name; nil for custom exercises.
    @Nullable var nameDE: String?
    let instructions: [String]
    let instructionsDE: [String]
    /// How-to images 0..<imageCount in the public bucket, see `ExerciseImages`.
    let imageCount: Int
    let createdAt: Date
    /// Empty from a Worker before ADR-011 and for old own exercises without a muscle.
    @OrAbsent var muscles: ExerciseMuscles = .absent
    /// Optionals, not `@Nullable`: a Worker before ADR-013 does not send these keys.
    let equipmentRaw: String?
    let notes: String?
    let archivedAt: Date?
    /// A plain optional: a Worker before ADR-016 does not send it; read it through `measure`.
    let measureRaw: String?
    /// Name and steps in the language the app asked for (ADR-019). Plain optionals: a Worker
    /// before ADR-019 does not send them.
    let localizedName: String?
    let localizedInstructions: [String]?

    enum CodingKeys: String, CodingKey {
        case id
        case userID = "user_id"
        case name
        case muscleGroup = "muscle_group"
        case kind
        case videoURL = "video_url"
        case nameDE = "name_de"
        case instructions
        case instructionsDE = "instructions_de"
        case imageCount = "image_count"
        case createdAt = "created_at"
        case muscles
        case equipmentRaw = "equipment"
        case notes
        case archivedAt = "archived_at"
        case measureRaw = "measure"
        case localizedName = "display_name"
        case localizedInstructions = "display_instructions"
    }
}

/// `ExerciseSummary`: a list row from `GET /api/exercises?fields=summary` (#201), an `Exercise`
/// without the how-to steps. `GET /api/exercises/{id}` still has them. A Worker from before #201
/// ignores `fields` and sends the full `Exercise`; its extra keys are ignored here.
struct ExerciseSummary: Decodable, Sendable, Equatable, Identifiable, ExerciseRow {
    let id: String
    @Nullable var userID: String?
    let name: String
    let muscleGroup: String
    let kind: ExerciseKind
    @Nullable var videoURL: String?
    @Nullable var nameDE: String?
    let imageCount: Int
    let createdAt: Date
    /// Empty from a Worker before ADR-011 and for old own exercises without a muscle.
    @OrAbsent var muscles: ExerciseMuscles = .absent
    let equipmentRaw: String?
    let notes: String?
    let archivedAt: Date?
    let measureRaw: String?

    /// Name in the language the app asked for (ADR-019); nil from a Worker that predates it.
    let localizedName: String?
    /// Optional on the wire (#436): true only when the Worker says no gear is needed. Missing from
    /// an old Worker or cached answer, never inferred from `equipment`.
    let equipmentFree: Bool?

    enum CodingKeys: String, CodingKey {
        case id
        case userID = "user_id"
        case name
        case muscleGroup = "muscle_group"
        case kind
        case videoURL = "video_url"
        case nameDE = "name_de"
        case imageCount = "image_count"
        case createdAt = "created_at"
        case muscles
        case equipmentRaw = "equipment"
        case notes
        case archivedAt = "archived_at"
        case measureRaw = "measure"
        case localizedName = "display_name"
        case equipmentFree = "equipment_free"
    }

    /// The info sheet has more than the name to show: images, a note, or a video. Steps arrive
    /// with the detail, so a summary cannot tell whether they exist.
    var hasHowTo: Bool { imageCount > 0 || notes != nil || videoURL != nil }
}

extension ExerciseSummary {
    /// A written exercise as the catalog list keeps it (#201): the steps stay on the detail by id.
    init(_ exercise: Exercise) {
        id = exercise.id
        _userID = Nullable(wrappedValue: exercise.userID)
        name = exercise.name
        muscleGroup = exercise.muscleGroup
        kind = exercise.kind
        _videoURL = Nullable(wrappedValue: exercise.videoURL)
        _nameDE = Nullable(wrappedValue: exercise.nameDE)
        imageCount = exercise.imageCount
        createdAt = exercise.createdAt
        _muscles = OrAbsent(wrappedValue: exercise.muscles)
        equipmentRaw = exercise.equipmentRaw
        notes = exercise.notes
        archivedAt = exercise.archivedAt
        measureRaw = exercise.measureRaw
        localizedName = exercise.localizedName
        equipmentFree = exercise.equipmentFree
    }
}

/// One ranked swap candidate from `GET /api/exercises/:id/similar` (issue #276): an exercise plus
/// how many secondary muscles it shares with the current one and when the user last trained it.
struct ExerciseSuggestion: Decodable, Sendable, Equatable, Identifiable {
    let exercise: Exercise
    let sharedSecondary: Int
    let lastUsedOn: CalendarDate?

    var id: String { exercise.id }

    private enum ExtraKeys: String, CodingKey {
        case sharedSecondary = "shared_secondary"
        case lastUsedOn = "last_used_on"
    }

    init(from decoder: any Decoder) throws {
        exercise = try Exercise(from: decoder)
        let extra = try decoder.container(keyedBy: ExtraKeys.self)
        sharedSecondary = try extra.decode(Int.self, forKey: .sharedSecondary)
        lastUsedOn = try extra.decodeIfPresent(CalendarDate.self, forKey: .lastUsedOn)
    }
}

struct ExerciseSuggestions: Decodable, Sendable, Equatable {
    let suggestions: [ExerciseSuggestion]
}

/// `Set`. Named `SetEntry` as in src/types.ts, because `Set` is the Swift collection. A set of a
/// cardio exercise carries `durationS` and has reps 1 and weight 0; a strength set has no interval.
struct SetEntry: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let setNumber: Int
    let reps: Int
    let weightKg: Double
    @Nullable var durationS: Int?
    @Nullable var distanceM: Int?
    @Nullable var level: Int?
    /// A warm-up strength set; no statistic counts it (ADR-009). It sits in `warmupSets`.
    @OrAbsent var warmup: Bool = false
    /// How the set was performed (#288); nil from a Worker before it, unknown values read as normal.
    var setTypeRaw: String? = nil
    /// Rate of perceived exertion, 1 to 10 in half steps; nil when not recorded.
    var rpe: Double? = nil
    /// Reps in reserve, 0 to 10; nil when not recorded.
    var rir: Int? = nil

    enum CodingKeys: String, CodingKey {
        case id
        case setNumber = "set_number"
        case reps
        case weightKg = "weight_kg"
        case durationS = "duration_s"
        case distanceM = "distance_m"
        case level
        case warmup
        case setTypeRaw = "set_type"
        case rpe
        case rir
    }

    var setType: SetType { SetType(raw: setTypeRaw) }

    /// The interval of a cardio set, nil for a strength set. A time set also has `durationS`; its
    /// entry's `isTimed` tells the two apart.
    var cardio: CardioInterval? {
        durationS.map { CardioInterval(durationS: $0, level: level, distanceM: distanceM) }
    }
}

struct WorkoutExercise: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let exerciseID: String
    let exerciseName: String
    @Nullable var exerciseNameDE: String?
    /// The name in the app language (ADR-019); nil from a Worker that predates it.
    var exerciseDisplayName: String? = nil
    let position: Int
    @Nullable var notes: String?
    /// Same number as adjacent entries: one superset (ADR-012); nil from a Worker that predates it.
    @OrAbsent var superset: Int? = nil
    /// Warm-ups before the work sets; empty from a Worker that predates them.
    @OrAbsent var warmupSets: [SetEntry] = []
    /// Work sets only.
    let sets: [SetEntry]
    /// A plain optional: a Worker before ADR-016 does not send it.
    let exerciseMeasureRaw: String?
    /// A plain optional: a Worker before ADR-029 does not send it; nil on catalog rows.
    let exerciseEquipmentRaw: String?

    enum CodingKeys: String, CodingKey {
        case id
        case exerciseID = "exercise_id"
        case exerciseName = "exercise_name"
        case exerciseNameDE = "exercise_name_de"
        case exerciseDisplayName = "exercise_display_name"
        case position
        case notes
        case superset
        case warmupSets = "warmup_sets"
        case sets
        case exerciseMeasureRaw = "exercise_measure"
        case exerciseEquipmentRaw = "exercise_equipment"
    }

    var displayName: String { ExerciseName.shown(display: exerciseDisplayName, german: exerciseNameDE, english: exerciseName) }

    /// A time exercise: `durationS` of each set is the hold, not a cardio interval (ADR-016).
    var isTimed: Bool { ExerciseMeasure(raw: exerciseMeasureRaw) == .time }

    /// Barbell plate hints apply only to a barbell exercise (ADR-029).
    var equipment: ExerciseEquipment? { exerciseEquipmentRaw.flatMap(ExerciseEquipment.init(rawValue:)) }

    /// Warm-ups first, then work sets, as logged.
    var allSets: [SetEntry] { warmupSets + sets }

    /// "Aufwärmen 1" or "Satz 1", counted by position in its group rather than by `setNumber`,
    /// which counts the warm-ups too.
    func label(of set: SetEntry) -> String {
        let group = set.warmup ? warmupSets : sets
        let number = (group.firstIndex { $0.id == set.id } ?? 0) + 1
        return set.warmup ? String(localized: "Aufwärmen \(number)") : String(localized: "Satz \(number)")
    }
}

/// `StrengthWorkout` without its `type` tag; `Workout` owns the tag.
struct StrengthWorkout: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let clientRequestID: String?
    let performedOn: CalendarDate
    @Nullable var notes: String?
    let exercises: [WorkoutExercise]
    let createdAt: Date
    let updatedAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case clientRequestID = "client_request_id"
        case performedOn = "performed_on"
        case notes
        case exercises
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }
}

/// `BikeWorkout` without its `type` tag; `Workout` owns the tag.
struct BikeWorkout: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let clientRequestID: String?
    let performedOn: CalendarDate
    @Nullable var notes: String?
    let durationMin: Int
    let distanceKm: Double?
    let kcal: Int?
    let createdAt: Date
    let updatedAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case clientRequestID = "client_request_id"
        case performedOn = "performed_on"
        case notes
        case durationMin = "duration_min"
        case distanceKm = "distance_km"
        case kcal
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }
}

/// `SwimWorkout` without its `type` tag (ADR-017). `poolLengthM` is nil in open water.
struct SwimWorkout: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let clientRequestID: String?
    let performedOn: CalendarDate
    @Nullable var notes: String?
    let durationMin: Int
    let distanceM: Int?
    let poolLengthM: Int?
    let kcal: Int?
    let createdAt: Date
    let updatedAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case clientRequestID = "client_request_id"
        case performedOn = "performed_on"
        case notes
        case durationMin = "duration_min"
        case distanceM = "distance_m"
        case poolLengthM = "pool_length_m"
        case kcal
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }

    /// Whole lengths of the pool; nil in open water or without a distance.
    var laps: Int? {
        guard let distanceM, let poolLengthM, poolLengthM > 0 else { return nil }
        return distanceM / poolLengthM
    }
}

/// `Workout`, the `oneOf` over `type`. A strength session without `exercises` or a bike
/// session without `duration_min` cannot be built, so no view has to handle one.
enum Workout: Codable, Sendable, Equatable, Identifiable {
    case strength(StrengthWorkout)
    case bike(BikeWorkout)
    case swim(SwimWorkout)

    var id: String {
        switch self {
        case .strength(let session): session.id
        case .bike(let session): session.id
        case .swim(let session): session.id
        }
    }

    var performedOn: CalendarDate {
        switch self {
        case .strength(let session): session.performedOn
        case .bike(let session): session.performedOn
        case .swim(let session): session.performedOn
        }
    }

    private enum TagKey: String, CodingKey {
        case type
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: TagKey.self)
        switch try container.decode(WorkoutType.self, forKey: .type) {
        case .strength: self = .strength(try StrengthWorkout(from: decoder))
        case .bike: self = .bike(try BikeWorkout(from: decoder))
        case .swim: self = .swim(try SwimWorkout(from: decoder))
        }
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: TagKey.self)
        switch self {
        case .strength(let session):
            try container.encode(WorkoutType.strength, forKey: .type)
            try session.encode(to: encoder)
        case .bike(let session):
            try container.encode(WorkoutType.bike, forKey: .type)
            try session.encode(to: encoder)
        case .swim(let session):
            try container.encode(WorkoutType.swim, forKey: .type)
            try session.encode(to: encoder)
        }
    }
}
