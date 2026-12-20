import Foundation

// Categories, equipment needs and ready workouts from openapi.json (ADR-037). Every field is
// optional on the wire: a Worker before ADR-037 sends none of them.

/// The category ids this app shows. `allCases` is the section order; the app owns the labels.
/// An id the server adds later is ignored until an app update knows it.
enum WorkoutCategory: String, CaseIterable, Sendable, Identifiable {
    case gym
    case home
    case dumbbells
    case fullBody = "full_body"
    case upperBody = "upper_body"
    case lowerBody = "lower_body"
    case core
    case mobility

    var id: Self { self }

    var label: String {
        switch self {
        case .gym: String(localized: "Studio")
        case .home: String(localized: "Zuhause")
        case .dumbbells: String(localized: "Kurzhanteln")
        case .fullBody: String(localized: "Ganzkörper")
        case .upperBody: String(localized: "Oberkörper")
        case .lowerBody: String(localized: "Unterkörper")
        case .core: String(localized: "Rumpf")
        case .mobility: String(localized: "Beweglichkeit")
        }
    }

    /// The known ids in the server's order; unknown ones dropped.
    static func known(_ raw: [String]) -> [WorkoutCategory] {
        raw.compactMap(WorkoutCategory.init(rawValue:))
    }

    init(_ equipment: ProgramEquipment) {
        switch equipment {
        case .gym: self = .gym
        case .dumbbells: self = .dumbbells
        case .home: self = .home
        }
    }
}

/// Items of one section, in the order they came.
struct CategorySection<Item: Identifiable>: Identifiable {
    let category: WorkoutCategory
    let items: [Item]

    var id: WorkoutCategory { category }
}

enum CategorySections {
    /// Groups by each item's section in `WorkoutCategory` order; an item without one is left out.
    static func group<Item: Identifiable>(_ items: [Item], by section: (Item) -> WorkoutCategory?) -> [CategorySection<Item>] {
        WorkoutCategory.allCases.compactMap { category in
            let members = items.filter { section($0) == category }
            return members.isEmpty ? nil : CategorySection(category: category, items: members)
        }
    }
}

enum EquipmentNeed {
    /// An equipment value this app does not know counts as `other`: never shown as "ohne Geräte".
    static func parse(_ raw: [String]) -> [ExerciseEquipment] {
        raw.map { ExerciseEquipment(rawValue: $0) ?? .other }
    }
}

struct ReadyWorkoutExercise: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let exerciseID: String
    let exerciseName: String
    @Nullable var exerciseNameDE: String?
    var exerciseDisplayName: String? = nil
    let position: Int
    let sets: Int
    let reps: Int
    let restSeconds: Int
    @Nullable var durationS: Int?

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
    }

    var displayName: String { ExerciseName.shown(display: exerciseDisplayName, german: exerciseNameDE, english: exerciseName) }
}

/// A built-in single workout; starting it creates an ordinary plan.
struct ReadyWorkout: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let title: String
    @Nullable var description: String?
    var displayTitle: String? = nil
    var displayDescription: String? = nil
    @OrAbsent var categoriesRaw: [String] = []
    @OrAbsent var requiresRaw: [String] = []
    @OrAbsent var estimatedMinutes: Int? = nil
    let exercises: [ReadyWorkoutExercise]

    enum CodingKeys: String, CodingKey {
        case id
        case title
        case description
        case displayTitle = "display_title"
        case displayDescription = "display_description"
        case categoriesRaw = "categories"
        case requiresRaw = "requires"
        case estimatedMinutes = "estimated_minutes"
        case exercises
    }

    var shownTitle: String { displayTitle ?? title }
    var categories: [WorkoutCategory] { WorkoutCategory.known(categoriesRaw) }
    /// The first known category; none leaves the workout out of every section.
    var section: WorkoutCategory? { categories.first }
    var requires: [ExerciseEquipment] { EquipmentNeed.parse(requiresRaw) }
}

struct ReadyWorkoutList: Codable, Sendable, Equatable {
    let readyWorkouts: [ReadyWorkout]

    enum CodingKeys: String, CodingKey {
        case readyWorkouts = "ready_workouts"
    }
}

private struct ReadyWorkoutPlanBody: Encodable {
    let plannedOn: CalendarDate
    let clientRequestID: String

    enum CodingKeys: String, CodingKey {
        case plannedOn = "planned_on"
        case clientRequestID = "client_request_id"
    }
}

extension Endpoint where Response == ReadyWorkoutList {
    /// `404` on a Worker before ADR-037; the app then shows no ready workouts. No `gym` query when
    /// no gym is configured, so the list stays the old unfiltered one.
    static func readyWorkouts(gymActive: Bool) -> Self {
        Endpoint(.get, ["api", "ready-workouts"], query: GymActiveQuery.items(active: gymActive))
    }
}

extension Endpoint where Response == Plan {
    /// `201` on create, `200` on a replayed `client_request_id`.
    static func planReadyWorkout(id: String, on day: CalendarDate, requestID: String) throws(UnencodableBody) -> Self {
        let body = ReadyWorkoutPlanBody(plannedOn: day, clientRequestID: requestID)
        return Endpoint(.post, ["api", "ready-workouts", id, "plan"], body: try MakarraJSON.encode(body))
    }
}
