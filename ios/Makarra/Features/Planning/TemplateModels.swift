import Foundation

// `Template` and its parts from openapi.json (ADR-006). A template is a plan without a date; with
// weekdays and not paused it is a routine the server plans for the next 7 days.

/// ISO weekday as the API sends it: 1 is Monday, 7 is Sunday.
enum Weekday: Int, Codable, Sendable, CaseIterable, Comparable, Identifiable {
    case monday = 1, tuesday, wednesday, thursday, friday, saturday, sunday

    var id: Int { rawValue }

    /// "Mo" … "So", the German short names on the chips and in "jeden Mo, Do".
    var short: String {
        switch self {
        case .monday: String(localized: "Mo")
        case .tuesday: String(localized: "Di")
        case .wednesday: String(localized: "Mi")
        case .thursday: String(localized: "Do")
        case .friday: String(localized: "Fr")
        case .saturday: String(localized: "Sa")
        case .sunday: String(localized: "So")
        }
    }

    static func < (lhs: Weekday, rhs: Weekday) -> Bool { lhs.rawValue < rhs.rawValue }
}

/// `progressive`: each routine plan takes the last session's heaviest weight. `fixed`: the template's.
enum TemplateWeights: String, Codable, Sendable {
    case progressive
    case fixed
}

struct TemplateSet: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let setNumber: Int
    let reps: Int
    @Nullable var weightKg: Double?
    let restSeconds: Int
    @Nullable var durationS: Int?
    @Nullable var distanceM: Int?
    @Nullable var level: Int?
    @OrAbsent var warmup: Bool = false

    enum CodingKeys: String, CodingKey {
        case id
        case setNumber = "set_number"
        case reps
        case weightKg = "weight_kg"
        case restSeconds = "rest_seconds"
        case durationS = "duration_s"
        case distanceM = "distance_m"
        case level
        case warmup
    }

    /// The target interval of a cardio set, nil for a strength set.
    var cardio: CardioInterval? {
        durationS.map { CardioInterval(durationS: $0, level: level, distanceM: distanceM) }
    }
}

struct TemplateExercise: Codable, Sendable, Equatable, Identifiable {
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
    @OrAbsent var warmupSets: [TemplateSet] = []
    /// Work sets only.
    let sets: [TemplateSet]
    /// A plain optional: a Worker before ADR-016 does not send it.
    let exerciseMeasureRaw: String?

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
    }

    var displayName: String { ExerciseName.shown(display: exerciseDisplayName, german: exerciseNameDE, english: exerciseName) }

    /// A time exercise: `durationS` of each set is the target hold (ADR-016).
    var isTimed: Bool { ExerciseMeasure(raw: exerciseMeasureRaw) == .time }
}

struct Template: Codable, Sendable, Equatable, Identifiable {
    let id: String
    @Nullable var clientRequestID: String?
    let title: String
    @Nullable var notes: String?
    let weekdays: [Weekday]
    let weights: TemplateWeights
    let paused: Bool
    let exercises: [TemplateExercise]
    let createdAt: Date
    let updatedAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case clientRequestID = "client_request_id"
        case title
        case notes
        case weekdays
        case weights
        case paused
        case exercises
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }

    /// A routine plans itself on its weekdays; a template without weekdays is only a starting point.
    var isRoutine: Bool { !weekdays.isEmpty }
}

/// `weights` is the template's server-extensible enum: a routine with a weight mode newer than this
/// app is left out of the list instead of failing it (AGENTS.md rule 6).
extension Template: TaggedElement {
    typealias Tag = TemplateWeights
    static var tagKey: String { "weights" }
}

struct TemplateList: Codable, Sendable, Equatable {
    let templates: [Template]

    enum CodingKeys: String, CodingKey {
        case templates
    }

    init(templates: [Template]) {
        self.templates = templates
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        templates = try container.decode(KnownElements<Template>.self, forKey: .templates).elements
    }
}

/// One target set of `POST /api/plans` and `POST /api/templates`: reps and an optional weight, a
/// hold in seconds (ADR-016), or a cardio interval. A nil weight, level, or distance is left out.
enum NewTargetSet: Encodable, Sendable, Equatable {
    case strength(reps: Int, weightKg: Double?, restSeconds: Int)
    case hold(seconds: Int, weightKg: Double?, restSeconds: Int)
    case cardio(CardioInterval, restSeconds: Int)

    private enum CodingKeys: String, CodingKey {
        case reps
        case weightKg = "weight_kg"
        case restSeconds = "rest_seconds"
        case durationS = "duration_s"
        case distanceM = "distance_m"
        case level
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .strength(let reps, let weightKg, let restSeconds):
            try container.encode(reps, forKey: .reps)
            try container.encodeIfPresent(weightKg, forKey: .weightKg)
            try container.encode(restSeconds, forKey: .restSeconds)
        case .hold(let seconds, let weightKg, let restSeconds):
            try container.encode(seconds, forKey: .durationS)
            try container.encodeIfPresent(weightKg, forKey: .weightKg)
            try container.encode(restSeconds, forKey: .restSeconds)
        case .cardio(let interval, let restSeconds):
            try container.encode(interval.durationS, forKey: .durationS)
            try container.encodeIfPresent(interval.level, forKey: .level)
            try container.encodeIfPresent(interval.distanceM, forKey: .distanceM)
            try container.encode(restSeconds, forKey: .restSeconds)
        }
    }
}

/// `warmupSets` and `superset` are always sent, also empty and `null`: a `PATCH /api/templates/:id`
/// without them keeps the stored warm-ups and groups (ADR-009, ADR-012), so leaving them out could
/// never clear them.
struct NewTargetExercise: Encodable, Sendable, Equatable {
    let exerciseID: String
    @Nullable var superset: Int? = nil
    var warmupSets: [NewTargetSet] = []
    let sets: [NewTargetSet]

    enum CodingKeys: String, CodingKey {
        case exerciseID = "exercise_id"
        case superset
        case warmupSets = "warmup_sets"
        case sets
    }
}

/// `POST /api/plans`. `clientRequestID` makes a retry return the plan instead of a second one.
struct NewPlanBody: Encodable, Sendable, Equatable {
    let clientRequestID: String
    let plannedOn: CalendarDate
    let title: String
    let exercises: [NewTargetExercise]

    enum CodingKeys: String, CodingKey {
        case clientRequestID = "client_request_id"
        case plannedOn = "planned_on"
        case title
        case exercises
    }
}

/// `POST /api/templates`. Empty `weekdays` saves a template that is no routine.
struct NewTemplateBody: Encodable, Sendable, Equatable {
    let clientRequestID: String
    let title: String
    let weekdays: [Weekday]
    let weights: TemplateWeights
    let exercises: [NewTargetExercise]

    enum CodingKeys: String, CodingKey {
        case clientRequestID = "client_request_id"
        case title
        case weekdays
        case weights
        case exercises
    }
}

/// `PATCH /api/templates/:id` from the planning sheet. `exercises` replaces the whole list; the
/// pause state is left alone.
struct TemplateUpdate: Encodable, Sendable, Equatable {
    let title: String
    let weekdays: [Weekday]
    let weights: TemplateWeights
    let exercises: [NewTargetExercise]
}

private struct TemplatePause: Encodable {
    let paused: Bool
}

private struct TemplateTitle: Encodable {
    let title: String
}

extension Endpoint where Response == TemplateList {
    static var templates: Self { Endpoint(.get, ["api", "templates"]) }
}

extension Endpoint where Response == Template {
    /// `201` on create, `200` on a replayed `client_request_id`. With weekdays the server plans the
    /// next 7 days before it answers.
    static func createTemplate(_ body: NewTemplateBody) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "templates"], body: try MakarraJSON.encode(body))
    }

    static func updateTemplate(id: String, _ update: TemplateUpdate) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "templates", id], body: try MakarraJSON.encode(update))
    }

    static func pauseTemplate(id: String, paused: Bool) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "templates", id], body: try MakarraJSON.encode(TemplatePause(paused: paused)))
    }

    /// Order, set count, reps and weights of a strength session, with 120 s rest.
    static func templateFromSession(id: String, title: String) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "sessions", id, "template"], body: try MakarraJSON.encode(TemplateTitle(title: title)))
    }
}

extension Endpoint where Response == Plan {
    static func createPlan(_ body: NewPlanBody) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "plans"], body: try MakarraJSON.encode(body))
    }
}

extension Endpoint where Response == Deleted {
    static func deleteTemplate(id: String) -> Self { Endpoint(.delete, ["api", "templates", id]) }
}

enum RoutineFormat {
    /// "jeden Mo, Do", "jeden Tag" for all seven, "keine Tage" for none.
    static func weekdays(_ days: [Weekday]) -> String {
        let sorted = Set(days).sorted()
        if sorted.isEmpty { return String(localized: "keine Tage") }
        if sorted.count == Weekday.allCases.count { return String(localized: "jeden Tag") }
        return String(localized: "jeden \(sorted.map(\.short).joined(separator: ", "))")
    }

    /// The routine line in the Kraft tab: weekdays, and "pausiert" while paused.
    static func line(_ template: Template) -> String {
        let days = weekdays(template.weekdays)
        return template.paused ? String(localized: "\(days) · pausiert") : days
    }
}
