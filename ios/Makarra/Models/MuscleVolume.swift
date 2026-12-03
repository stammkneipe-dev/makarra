import Foundation

/// The muscle groups of `GET /api/stats/muscles` (ADR-011), in taxonomy order.
enum Muscle: String, Codable, Sendable, CaseIterable {
    case chest
    case back
    case shoulders
    case biceps
    case triceps
    case forearms
    case quads
    case hamstrings
    case glutes
    case calves
    case abs

    var label: LocalizedStringResource {
        switch self {
        case .chest: LocalizedStringResource("muscle.chest", defaultValue: "Brust")
        case .back: LocalizedStringResource("muscle.back", defaultValue: "Rücken")
        case .shoulders: LocalizedStringResource("muscle.shoulders", defaultValue: "Schultern")
        case .biceps: LocalizedStringResource("muscle.biceps", defaultValue: "Bizeps")
        case .triceps: LocalizedStringResource("muscle.triceps", defaultValue: "Trizeps")
        case .forearms: LocalizedStringResource("muscle.forearms", defaultValue: "Unterarme")
        case .quads: LocalizedStringResource("muscle.quads", defaultValue: "Quadrizeps")
        case .hamstrings: LocalizedStringResource("muscle.hamstrings", defaultValue: "Beinbeuger")
        case .glutes: LocalizedStringResource("muscle.glutes", defaultValue: "Gesäß")
        case .calves: LocalizedStringResource("muscle.calves", defaultValue: "Waden")
        case .abs: LocalizedStringResource("muscle.abs", defaultValue: "Bauch")
        }
    }
}

/// One muscle in one week. `sets` is fractional: primary 1, secondary 0.5.
struct MuscleWeekVolume: Codable, Sendable, Equatable {
    let muscle: Muscle
    let sets: Double
    let directSets: Int
    let tonnageKg: Double

    enum CodingKeys: String, CodingKey {
        case muscle
        case sets
        case directSets = "direct_sets"
        case tonnageKg = "tonnage_kg"
    }
}

struct MuscleWeek: Decodable, Sendable, Equatable {
    let weekStart: CalendarDate
    let weekEnd: CalendarDate
    let muscles: [MuscleWeekVolume]
    let unassignedSets: Int

    enum CodingKeys: String, CodingKey {
        case weekStart = "week_start"
        case weekEnd = "week_end"
        case muscles
        case unassignedSets = "unassigned_sets"
    }

    init(weekStart: CalendarDate, weekEnd: CalendarDate, muscles: [MuscleWeekVolume], unassignedSets: Int) {
        self.weekStart = weekStart
        self.weekEnd = weekEnd
        self.muscles = muscles
        self.unassignedSets = unassignedSets
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        weekStart = try container.decode(CalendarDate.self, forKey: .weekStart)
        weekEnd = try container.decode(CalendarDate.self, forKey: .weekEnd)
        muscles = try container.decode(KnownElements<MuscleWeekVolume>.self, forKey: .muscles).elements
        unassignedSets = try container.decode(Int.self, forKey: .unassignedSets)
    }

    func sets(_ muscle: Muscle) -> Double {
        muscles.first { $0.muscle == muscle }?.sets ?? 0
    }
}

/// This week against the mean of the earlier trained weeks; `averageSets` is nil without such weeks.
struct MuscleSummary: Codable, Sendable, Equatable {
    let muscle: Muscle
    let currentSets: Double
    @Nullable var averageSets: Double?
    let weeksAveraged: Int

    enum CodingKeys: String, CodingKey {
        case muscle
        case currentSets = "current_sets"
        case averageSets = "average_sets"
        case weeksAveraged = "weeks_averaged"
    }
}

/// `GET /api/stats/muscles`. Both lists skip muscle ids this app version does not know.
struct MuscleVolumeResponse: Decodable, Sendable, Equatable {
    let weeks: [MuscleWeek]
    let summary: [MuscleSummary]

    enum CodingKeys: String, CodingKey {
        case weeks
        case summary
    }

    init(weeks: [MuscleWeek], summary: [MuscleSummary]) {
        self.weeks = weeks
        self.summary = summary
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        weeks = try container.decode([MuscleWeek].self, forKey: .weeks)
        summary = try container.decode(KnownElements<MuscleSummary>.self, forKey: .summary).elements
    }
}

extension MuscleWeekVolume: TaggedElement {
    typealias Tag = Muscle
    static var tagKey: String { "muscle" }
}

extension MuscleSummary: TaggedElement {
    typealias Tag = Muscle
    static var tagKey: String { "muscle" }
}

extension Endpoint where Response == MuscleVolumeResponse {
    static func muscleVolume(weeks: Int? = nil) -> Self {
        Endpoint(.get, ["api", "stats", "muscles"], query: weeks.map { [URLQueryItem(name: "weeks", value: String($0))] } ?? [])
    }
}
