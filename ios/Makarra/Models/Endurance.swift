import Foundation

// Endurance plans from /api/endurance-plans (triathlon T1/T2). Recipes are read-only in the app:
// the trainer or the person plans them, the app only shows steps, totals and resolved targets.

enum EnduranceDiscipline: String, Codable, Sendable, CaseIterable {
    case run
    case bike
    case swim

    var label: String {
        switch self {
        case .run: String(localized: "Laufen")
        case .bike: String(localized: "Rad")
        case .swim: String(localized: "Schwimmen")
        }
    }

    var symbol: String {
        switch self {
        case .run: "figure.run"
        case .bike: "bicycle"
        case .swim: "figure.pool.swim"
        }
    }
}

/// One target of a step. Exactly one of seconds or value is set, depending on kind.
struct EnduranceTarget: Codable, Sendable, Equatable {
    let kind: String
    let seconds: Int?
    let value: Int?
}

struct EnduranceStep: Codable, Sendable, Equatable {
    let role: String
    let durationS: Int?
    let distanceM: Int?
    let recoveryKind: String?
    let sendOffS: Int?
    let target: EnduranceTarget?

    enum CodingKeys: String, CodingKey {
        case role
        case durationS = "duration_s"
        case distanceM = "distance_m"
        case recoveryKind = "recovery_kind"
        case sendOffS = "send_off_s"
        case target
    }

    var roleLabel: String {
        switch role {
        case "warmup": String(localized: "Aufwärmen")
        case "recovery": String(localized: "Erholung")
        case "cooldown": String(localized: "Auslaufen")
        default: String(localized: "Arbeit")
        }
    }
}

struct EnduranceBlock: Codable, Sendable, Equatable {
    let repeatCount: Int
    let steps: [EnduranceStep]

    enum CodingKeys: String, CodingKey {
        case repeatCount = "repeat"
        case steps
    }
}

struct EnduranceRecipe: Codable, Sendable, Equatable {
    let version: Int
    let discipline: EnduranceDiscipline
    let poolLengthM: Int?
    let blocks: [EnduranceBlock]
}

/// The planned totals the Worker computed with the T1 rules; never stored.
struct EnduranceSummary: Codable, Sendable, Equatable {
    let warmupS: Int
    let workS: Int
    let recoveryS: Int
    let cooldownS: Int
    let totalS: Int
    let workM: Int?
    let totalM: Int?

    enum CodingKeys: String, CodingKey {
        case warmupS = "warmup_s"
        case workS = "work_s"
        case recoveryS = "recovery_s"
        case cooldownS = "cooldown_s"
        case totalS = "total_s"
        case workM = "work_m"
        case totalM = "total_m"
    }

    var durationLabel: String { String(localized: "Gesamt \(EnduranceFormat.clock(totalS))") }

    var distanceLabel: String? { totalM.map(EnduranceFormat.meters) }

    var splitLabels: [String] {
        var parts: [String] = []
        if workS > 0 { parts.append(String(localized: "Arbeit \(EnduranceFormat.clock(workS))")) }
        if recoveryS > 0 { parts.append(String(localized: "Erholung \(EnduranceFormat.clock(recoveryS))")) }
        let frame = warmupS + cooldownS
        if frame > 0 { parts.append(String(localized: "Rahmen \(EnduranceFormat.clock(frame))")) }
        return parts
    }

    var line: String {
        var parts = [durationLabel] + splitLabels
        if let distanceLabel { parts.append(distanceLabel) }
        return parts.joined(separator: " · ")
    }
}

struct EndurancePlan: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let plannedOn: CalendarDate
    let title: String
    let notes: String?
    let discipline: EnduranceDiscipline
    let recipeVersion: Int
    let recipe: EnduranceRecipe
    let revision: Int
    let createdAt: Date
    let updatedAt: Date
    /// Computed by the Worker; absent in an older reply or a stored row read without it.
    let summary: EnduranceSummary?

    enum CodingKeys: String, CodingKey {
        case id
        case plannedOn = "planned_on"
        case title
        case notes
        case discipline
        case recipeVersion = "recipe_version"
        case recipe
        case revision
        case createdAt = "created_at"
        case updatedAt = "updated_at"
        case summary
    }
}

extension EndurancePlan: TaggedElement {
    typealias Tag = EnduranceDiscipline

    static var tagKey: String { "discipline" }
}

/// A list that skips a discipline this app version does not know, like other tagged lists.
struct EndurancePlanList: Decodable, Sendable {
    let endurancePlans: [EndurancePlan]

    enum CodingKeys: String, CodingKey {
        case endurancePlans = "endurance_plans"
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        endurancePlans = try container.decode(KnownElements<EndurancePlan>.self, forKey: .endurancePlans).elements
    }
}

extension Endpoint where Response == EndurancePlanList {
    /// Both bounds are inclusive, like the strength plan list.
    static func endurancePlans(from: CalendarDate, to: CalendarDate) -> Self {
        Endpoint(.get, ["api", "endurance-plans"], query: [
            URLQueryItem(name: "from", value: from.description),
            URLQueryItem(name: "to", value: to.description),
        ])
    }
}

/// Display strings for recipes. Totals come from the Worker; only step targets are resolved here.
enum EnduranceFormat {
    /// "5:00", "43:36", "1:05:00" from an hour on.
    static func clock(_ seconds: Int) -> String { CardioFormat.duration(seconds) }

    /// "4:30" from 270 seconds.
    static func pace(_ seconds: Int) -> String { "\(seconds / 60):\(twoDigits(seconds % 60))" }

    static func meters(_ meters: Int) -> String { CardioFormat.distance(meters) }

    /// The step's measure: "400 m" or "10:00".
    static func measure(_ step: EnduranceStep) -> String {
        if let meters = step.distanceM { return Self.meters(meters) }
        return clock(step.durationS ?? 0)
    }

    /// The target as the person reads it. FTP watts appear only when an FTP is known.
    static func target(_ target: EnduranceTarget?, ftpW: Int?) -> String? {
        guard let target else { return nil }
        switch target.kind {
        case "pace_km":
            guard let seconds = target.seconds else { return nil }
            return pace(seconds) + "/km"
        case "pace_100m":
            guard let seconds = target.seconds else { return nil }
            return pace(seconds) + "/100 m"
        case "ftp_pct":
            guard let value = target.value else { return nil }
            let percent = "\(value) % FTP"
            guard let ftpW else { return percent }
            let watts = (value * ftpW + 50) / 100
            return percent + " · \(watts) W"
        case "hr_zone":
            guard let value = target.value else { return nil }
            return String(localized: "HF Z\(value)")
        case "rpe":
            guard let value = target.value else { return nil }
            return String(localized: "RPE \(value)")
        default:
            return nil
        }
    }

    /// "400 m · 4:30/km" for one step.
    static func step(_ step: EnduranceStep, ftpW: Int?) -> String {
        var parts = [measure(step)]
        if let target = target(step.target, ftpW: ftpW) { parts.append(target) }
        return parts.joined(separator: " · ")
    }

    private static func twoDigits(_ value: Int) -> String {
        value < 10 ? "0\(value)" : "\(value)"
    }
}
