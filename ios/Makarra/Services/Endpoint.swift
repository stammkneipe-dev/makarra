import Foundation

enum HTTPMethod: String, Sendable {
    case get = "GET"
    case post = "POST"
    case patch = "PATCH"
    case put = "PUT"
    case delete = "DELETE"
}

/// One `/api/*` route and the type its 2xx body decodes to. Path segments are kept apart so an
/// id is percent-encoded as one segment and can never add a path level.
struct Endpoint<Response: Decodable & Sendable>: Sendable {
    let method: HTTPMethod
    let path: [String]
    let query: [URLQueryItem]
    let body: Data?
    let requiresToken: Bool

    init(_ method: HTTPMethod, _ path: [String], query: [URLQueryItem] = [], body: Data? = nil, requiresToken: Bool = true) {
        self.method = method
        self.path = path
        self.query = query
        self.body = body
        self.requiresToken = requiresToken
    }
}

/// `?type=` on `GET /api/sessions`.
typealias WorkoutFilter = WorkoutType

/// Request bodies. Create bodies omit ids and timestamps (PLAN.md, "Types").
/// A set is either reps and weight or one cardio interval; the server checks it against the
/// exercise kind and fills reps 1 and weight 0 for cardio. `nil` level or distance writes `null`.
enum NewSet: Encodable, Sendable, Equatable {
    case strength(reps: Int, weightKg: Double)
    /// A time set (ADR-016): seconds held, reps 1 on the server.
    case hold(seconds: Int, weightKg: Double)
    case cardio(CardioInterval)

    private enum CodingKeys: String, CodingKey {
        case reps
        case weightKg = "weight_kg"
        case durationS = "duration_s"
        case distanceM = "distance_m"
        case level
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .strength(let reps, let weightKg):
            try container.encode(reps, forKey: .reps)
            try container.encode(weightKg, forKey: .weightKg)
        case .hold(let seconds, let weightKg):
            try container.encode(seconds, forKey: .durationS)
            try container.encode(weightKg, forKey: .weightKg)
        case .cardio(let interval):
            try container.encode(interval.durationS, forKey: .durationS)
            try container.encode(interval.level, forKey: .level)
            try container.encode(interval.distanceM, forKey: .distanceM)
        }
    }
}

/// One logged set with its optional effort (#288): set type, RPE and RIR. A plain set encodes
/// exactly like `NewSet`, so an old Worker reads the body unchanged.
struct RatedSet: Encodable, Sendable, Equatable {
    let set: NewSet
    var setType: SetType?
    var rpe: Double?
    var rir: Int?

    init(_ set: NewSet, setType: SetType? = nil, rpe: Double? = nil, rir: Int? = nil) {
        self.set = set
        self.setType = setType
        self.rpe = rpe
        self.rir = rir
    }

    private enum CodingKeys: String, CodingKey {
        case setType = "set_type"
        case rpe
        case rir
    }

    func encode(to encoder: any Encoder) throws {
        try set.encode(to: encoder)
        var container = encoder.container(keyedBy: CodingKeys.self)
        if let setType, setType != .normal { try container.encode(setType, forKey: .setType) }
        try container.encodeIfPresent(rpe, forKey: .rpe)
        try container.encodeIfPresent(rir, forKey: .rir)
    }
}

/// `warmupSets` and `superset` are always sent, also empty and `null`, so the server never takes
/// this body for an old app's.
struct NewWorkoutExercise: Encodable, Sendable, Equatable {
    let exerciseID: String
    let notes: String?
    @Nullable var superset: Int? = nil
    var warmupSets: [RatedSet] = []
    let sets: [RatedSet]

    enum CodingKeys: String, CodingKey {
        case exerciseID = "exercise_id"
        case notes
        case superset
        case warmupSets = "warmup_sets"
        case sets
    }
}

/// `POST /api/session-exercises/:id/sets` and `PATCH /api/sets/:id` with the set's role.
struct SetWrite: Encodable, Sendable, Equatable {
    let set: NewSet
    let warmup: Bool

    private enum CodingKeys: String, CodingKey {
        case warmup
    }

    func encode(to encoder: any Encoder) throws {
        try set.encode(to: encoder)
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(warmup, forKey: .warmup)
    }
}

/// `POST /api/sessions`. `clientRequestID` is the idempotency key: a retry with the same key
/// returns the existing session instead of a second one.
enum NewWorkout: Encodable, Sendable, Equatable {
    case strength(clientRequestID: String, performedOn: CalendarDate, notes: String?, exercises: [NewWorkoutExercise])
    case bike(clientRequestID: String, performedOn: CalendarDate, notes: String?, durationMin: Int, distanceKm: Double?, kcal: Int?)
    /// `poolLengthM` nil is open water (ADR-017).
    case swim(clientRequestID: String, performedOn: CalendarDate, notes: String?, durationMin: Int, distanceM: Int?, poolLengthM: Int?, kcal: Int?)

    private enum CodingKeys: String, CodingKey {
        case type
        case clientRequestID = "client_request_id"
        case performedOn = "performed_on"
        case notes
        case exercises
        case durationMin = "duration_min"
        case distanceKm = "distance_km"
        case distanceM = "distance_m"
        case poolLengthM = "pool_length_m"
        case kcal
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .strength(let clientRequestID, let performedOn, let notes, let exercises):
            try container.encode(WorkoutType.strength, forKey: .type)
            try container.encode(clientRequestID, forKey: .clientRequestID)
            try container.encode(performedOn, forKey: .performedOn)
            try container.encode(notes, forKey: .notes)
            try container.encode(exercises, forKey: .exercises)
        case .bike(let clientRequestID, let performedOn, let notes, let durationMin, let distanceKm, let kcal):
            try container.encode(WorkoutType.bike, forKey: .type)
            try container.encode(clientRequestID, forKey: .clientRequestID)
            try container.encode(performedOn, forKey: .performedOn)
            try container.encode(notes, forKey: .notes)
            try container.encode(durationMin, forKey: .durationMin)
            try container.encode(distanceKm, forKey: .distanceKm)
            try container.encode(kcal, forKey: .kcal)
        case .swim(let clientRequestID, let performedOn, let notes, let durationMin, let distanceM, let poolLengthM, let kcal):
            try container.encode(WorkoutType.swim, forKey: .type)
            try container.encode(clientRequestID, forKey: .clientRequestID)
            try container.encode(performedOn, forKey: .performedOn)
            try container.encode(notes, forKey: .notes)
            try container.encode(durationMin, forKey: .durationMin)
            try container.encode(distanceM, forKey: .distanceM)
            try container.encode(poolLengthM, forKey: .poolLengthM)
            try container.encode(kcal, forKey: .kcal)
        }
    }
}

struct NewBodyweight: Encodable, Sendable, Equatable {
    let measuredOn: CalendarDate
    let weightKg: Double
    let notes: String?

    enum CodingKeys: String, CodingKey {
        case measuredOn = "measured_on"
        case weightKg = "weight_kg"
        case notes
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(measuredOn, forKey: .measuredOn)
        try container.encode(weightKg, forKey: .weightKg)
        try container.encode(notes, forKey: .notes)
    }
}

private struct AccountDeletion: Encodable {
    let email: String
}

/// `POST /api/measurements`. The kind is the server's string so a newer kind stays sendable.
struct NewMeasurement: Encodable, Sendable, Equatable {
    let measuredOn: CalendarDate
    let kind: String
    let valueCm: Double
    let notes: String?

    enum CodingKeys: String, CodingKey {
        case measuredOn = "measured_on"
        case kind
        case valueCm = "value_cm"
        case notes
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(measuredOn, forKey: .measuredOn)
        try container.encode(kind, forKey: .kind)
        try container.encode(valueCm, forKey: .valueCm)
        try container.encode(notes, forKey: .notes)
    }
}

/// `PATCH /api/measurements/:id` with the value and notes; the day and kind stay as they are.
struct MeasurementUpdate: Encodable, Sendable, Equatable {
    let valueCm: Double
    let notes: String?

    enum CodingKeys: String, CodingKey {
        case valueCm = "value_cm"
        case notes
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(valueCm, forKey: .valueCm)
        try container.encode(notes, forKey: .notes)
    }
}

/// `PATCH /api/profile` with every editable field. `heightCm == nil` writes `null` and clears the height.
struct ProfileUpdate: Encodable, Sendable, Equatable {
    let displayName: String
    let heightCm: Int?
    let weeklyStrengthTarget: Int
    /// Nil from callers that do not touch the plate settings (ADR-029); then the keys stay out.
    var barWeightKg: Double? = nil
    var enabledPlatesKg: [Double]? = nil
    var plateColors: [String: String]? = nil
    /// Nil keeps the key out, so a Worker before issue #438 still accepts an unrelated save.
    var limitedJoints: [String]? = nil

    enum CodingKeys: String, CodingKey {
        case displayName = "display_name"
        case heightCm = "height_cm"
        case weeklyStrengthTarget = "weekly_strength_target"
        case barWeightKg = "bar_weight_kg"
        case enabledPlatesKg = "enabled_plates_kg"
        case plateColors = "plate_colors"
        case limitedJoints = "limited_joints"
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(displayName, forKey: .displayName)
        try container.encode(heightCm, forKey: .heightCm)
        try container.encode(weeklyStrengthTarget, forKey: .weeklyStrengthTarget)
        if let barWeightKg { try container.encode(barWeightKg, forKey: .barWeightKg) }
        if let enabledPlatesKg { try container.encode(enabledPlatesKg, forKey: .enabledPlatesKg) }
        if let plateColors { try container.encode(plateColors, forKey: .plateColors) }
        if let limitedJoints { try container.encode(limitedJoints, forKey: .limitedJoints) }
    }
}

extension Endpoint where Response == Health {
    static var health: Self { Endpoint(.get, ["api", "health"], requiresToken: false) }
}

/// `PATCH /api/profile` with only the weekly target, so a stale copy of the other fields can
/// never undo newer profile edits (finding #26).
struct WeeklyStrengthTargetUpdate: Encodable, Sendable, Equatable {
    let weeklyStrengthTarget: Int

    enum CodingKeys: String, CodingKey {
        case weeklyStrengthTarget = "weekly_strength_target"
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(weeklyStrengthTarget, forKey: .weeklyStrengthTarget)
    }
}

extension Endpoint where Response == Profile {
    static var profile: Self { Endpoint(.get, ["api", "profile"]) }

    static func updateProfile(_ update: ProfileUpdate) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "profile"], body: try MakarraJSON.encode(update))
    }

    static func updateWeeklyStrengthTarget(_ target: Int) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "profile"], body: try MakarraJSON.encode(WeeklyStrengthTargetUpdate(weeklyStrengthTarget: target)))
    }
}

extension Endpoint where Response == AccountExport {
    static var export: Self { Endpoint(.get, ["api", "export"]) }
}

extension Endpoint where Response == TokenList {
    static var tokens: Self { Endpoint(.get, ["api", "tokens"]) }
}

extension Endpoint where Response == ExerciseList {
    static var exercises: Self { exercises(gymActive: false) }

    /// `gym=active` only when a gym is configured. The server then hides what that studio cannot do.
    static func exercises(gymActive: Bool) -> Self {
        Endpoint(.get, ["api", "exercises"], query: GymActiveQuery.items(active: gymActive))
    }
}

extension Endpoint where Response == Exercise {
    static func exercise(id: String) -> Self { Endpoint(.get, ["api", "exercises", id]) }
}

extension Endpoint where Response == ExerciseHistory {
    static func history(exerciseID: String, limit: Int? = nil) -> Self {
        Endpoint(.get, ["api", "exercises", exerciseID, "history"], query: limit.map { [URLQueryItem(name: "limit", value: String($0))] } ?? [])
    }
}

extension Endpoint where Response == PersonalBest {
    static func personalBest(exerciseID: String) -> Self {
        Endpoint(.get, ["api", "exercises", exerciseID, "personal-best"])
    }
}

extension Endpoint where Response == ProgressionResponse {
    static func progression(exerciseID: String) -> Self {
        Endpoint(.get, ["api", "exercises", exerciseID, "progression"])
    }
}

extension Endpoint where Response == WorkoutList {
    /// Without a type the list asks for swims too: the server leaves them out for apps that predate
    /// them (ADR-017).
    static func sessions(limit: Int? = nil, type: WorkoutFilter? = nil, before: CalendarDate? = nil) -> Self {
        var query: [URLQueryItem] = []
        if let limit { query.append(URLQueryItem(name: "limit", value: String(limit))) }
        if let type {
            query.append(URLQueryItem(name: "type", value: type.rawValue))
        } else {
            query.append(URLQueryItem(name: "include", value: WorkoutType.swim.rawValue))
        }
        if let before { query.append(URLQueryItem(name: "before", value: before.description)) }
        return Endpoint(.get, ["api", "sessions"], query: query)
    }
}

extension Endpoint where Response == Workout {
    static func session(id: String) -> Self { Endpoint(.get, ["api", "sessions", id]) }

    /// `201` on create, `200` on a replayed `client_request_id`; both decode to the session.
    static func createSession(_ session: NewWorkout) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "sessions"], body: try MakarraJSON.encode(session))
    }
}

extension Endpoint where Response == BodyweightList {
    static func bodyweight(limit: Int? = nil) -> Self {
        Endpoint(.get, ["api", "bodyweight"], query: limit.map { [URLQueryItem(name: "limit", value: String($0))] } ?? [])
    }
}

extension Endpoint where Response == Bodyweight {
    static func createBodyweight(_ entry: NewBodyweight) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "bodyweight"], body: try MakarraJSON.encode(entry))
    }
}

extension Endpoint where Response == TrendResponse {
    static func trend(weeks: Int? = nil) -> Self {
        Endpoint(.get, ["api", "bodyweight", "trend"], query: weeks.map { [URLQueryItem(name: "weeks", value: String($0))] } ?? [])
    }
}

extension Endpoint where Response == MeasurementList {
    static func measurements(limit: Int? = nil, kind: String? = nil) -> Self {
        var query: [URLQueryItem] = []
        if let kind { query.append(URLQueryItem(name: "kind", value: kind)) }
        if let limit { query.append(URLQueryItem(name: "limit", value: String(limit))) }
        return Endpoint(.get, ["api", "measurements"], query: query)
    }
}

extension Endpoint where Response == Measurement {
    static func createMeasurement(_ entry: NewMeasurement) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "measurements"], body: try MakarraJSON.encode(entry))
    }

    static func updateMeasurement(id: String, _ update: MeasurementUpdate) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "measurements", id], body: try MakarraJSON.encode(update))
    }
}

extension Endpoint where Response == MeasurementTrend {
    static func measurementTrend(kind: String, weeks: Int? = nil) -> Self {
        var query = [URLQueryItem(name: "kind", value: kind)]
        if let weeks { query.append(URLQueryItem(name: "weeks", value: String(weeks))) }
        return Endpoint(.get, ["api", "measurements", "trend"], query: query)
    }
}

extension Endpoint where Response == WeeksResponse {
    static func weeks(_ weeks: Int? = nil, target: Int? = nil) -> Self {
        var query: [URLQueryItem] = []
        if let weeks { query.append(URLQueryItem(name: "weeks", value: String(weeks))) }
        if let target { query.append(URLQueryItem(name: "target", value: String(target))) }
        return Endpoint(.get, ["api", "stats", "weeks"], query: query)
    }
}

extension Endpoint where Response == Deleted {
    static func deleteSession(id: String) -> Self { Endpoint(.delete, ["api", "sessions", id]) }
    static func deleteBodyweight(id: String) -> Self { Endpoint(.delete, ["api", "bodyweight", id]) }
    static func deleteMeasurement(id: String) -> Self { Endpoint(.delete, ["api", "measurements", id]) }
    static func revokeToken(id: String) -> Self { Endpoint(.delete, ["api", "tokens", id]) }

    /// `DELETE /api/account`. The email must match the account; a mismatch is `400`.
    static func deleteAccount(email: String) throws(UnencodableBody) -> Self {
        Endpoint(.delete, ["api", "account"], body: try MakarraJSON.encode(AccountDeletion(email: email)))
    }
}
