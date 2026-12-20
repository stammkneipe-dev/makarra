import Foundation

/// Which series a preview or apply changes: one routine or one running Trainingsplan.
enum PlanSeriesSource: Encodable, Sendable, Equatable {
    case routine(templateID: String)
    case program(programRunID: String)

    private enum CodingKeys: String, CodingKey {
        case kind
        case templateID = "template_id"
        case programRunID = "program_run_id"
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .routine(let id):
            try container.encode("routine", forKey: .kind)
            try container.encode(id, forKey: .templateID)
        case .program(let id):
            try container.encode("program", forKey: .kind)
            try container.encode(id, forKey: .programRunID)
        }
    }
}

/// One permanent change: new training days, or replaced exercises of one plan's workout.
enum PlanSeriesChange: Encodable, Sendable, Equatable {
    case weekdays([Weekday])
    case exercises(planID: String, exercises: [NewTargetExercise])

    private enum CodingKeys: String, CodingKey {
        case kind
        case weekdays
        case planID = "plan_id"
        case exercises
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .weekdays(let days):
            try container.encode("weekdays", forKey: .kind)
            try container.encode(days, forKey: .weekdays)
        case .exercises(let planID, let exercises):
            try container.encode("exercises", forKey: .kind)
            try container.encode(planID, forKey: .planID)
            try container.encode(exercises, forKey: .exercises)
        }
    }
}

struct PlanSeriesPreviewBody: Encodable, Sendable, Equatable {
    let source: PlanSeriesSource
    let change: PlanSeriesChange
    /// Monday of the week to change only that week; nil changes the series permanently.
    var weekStart: CalendarDate? = nil
    /// Plans the user leaves out to reduce the frequency once; the server skips them.
    var skipPlanIDs: [String]? = nil

    enum CodingKeys: String, CodingKey {
        case source, change
        case weekStart = "week_start"
        case skipPlanIDs = "skip_plan_ids"
    }
}

struct PlanSeriesApplyBody: Encodable, Sendable, Equatable {
    let source: PlanSeriesSource
    let change: PlanSeriesChange
    let revision: String
    /// Monday of the week to change only that week; nil changes the series permanently.
    var weekStart: CalendarDate? = nil
    /// Plans the user leaves out to reduce the frequency once; the server skips them.
    var skipPlanIDs: [String]? = nil

    enum CodingKeys: String, CodingKey {
        case source, change, revision
        case weekStart = "week_start"
        case skipPlanIDs = "skip_plan_ids"
    }
}

/// The source as the server echoes it. The contract's type says `id`, its example sends
/// `template_id`/`program_run_id`; both are read.
struct PlanSeriesSourceInfo: Decodable, Sendable, Equatable {
    let kind: String
    let title: String
    private let id: String?
    private let templateID: String?
    private let programRunID: String?

    enum CodingKeys: String, CodingKey {
        case kind, title, id
        case templateID = "template_id"
        case programRunID = "program_run_id"
    }

    var sourceID: String? { id ?? templateID ?? programRunID }
}

/// The change as echoed back, for the sheet's text.
struct PlanSeriesChangeInfo: Decodable, Sendable, Equatable {
    let kind: String
    let weekdays: [Weekday]?
    let planID: String?

    enum CodingKeys: String, CodingKey {
        case kind, weekdays
        case planID = "plan_id"
    }
}

struct PlanSeriesEntry: Decodable, Sendable, Equatable, Identifiable {
    let planID: String
    let action: String
    let reason: String
    let fromOn: CalendarDate
    let toOn: CalendarDate
    let fromWeekday: Weekday
    let toWeekday: Weekday
    let title: String
    let programSession: Int?

    enum CodingKeys: String, CodingKey {
        case planID = "plan_id"
        case action, reason, title
        case fromOn = "from_on"
        case toOn = "to_on"
        case fromWeekday = "from_weekday"
        case toWeekday = "to_weekday"
        case programSession = "program_session"
    }

    var id: String { planID }
    var moves: Bool { action == "move" }
}

struct PlanSeriesCreate: Decodable, Sendable, Equatable, Identifiable {
    let plannedOn: CalendarDate
    let originWeekday: Weekday
    let title: String
    let programSession: Int?

    enum CodingKeys: String, CodingKey {
        case plannedOn = "planned_on"
        case originWeekday = "origin_weekday"
        case title
        case programSession = "program_session"
    }

    var id: String { plannedOn.description + title }
}

struct PlanSeriesConflict: Decodable, Sendable, Equatable, Identifiable {
    let planID: String
    let reason: String
    let targetOn: CalendarDate
    let occupiedBy: String?

    enum CodingKeys: String, CodingKey {
        case planID = "plan_id"
        case reason
        case targetOn = "target_on"
        case occupiedBy = "occupied_by"
    }

    var id: String { planID + targetOn.description }
}

struct PlanSeriesSummary: Decodable, Sendable, Equatable {
    let move: Int
    let edit: Int
    let keep: Int
    let create: Int
    let conflicts: Int
}

struct PlanSeriesPreview: Decodable, Sendable, Equatable {
    let source: PlanSeriesSourceInfo
    let change: PlanSeriesChangeInfo
    let revision: String
    let today: CalendarDate
    let entries: [PlanSeriesEntry]
    let creates: [PlanSeriesCreate]
    let conflicts: [PlanSeriesConflict]
    let summary: PlanSeriesSummary
}

struct PlanSeriesPreviewEnvelope: Decodable, Sendable, Equatable {
    let preview: PlanSeriesPreview
}

struct PlanSeriesMoved: Decodable, Sendable, Equatable {
    let planID: String
    let fromOn: CalendarDate
    let toOn: CalendarDate

    enum CodingKeys: String, CodingKey {
        case planID = "plan_id"
        case fromOn = "from_on"
        case toOn = "to_on"
    }
}

struct PlanSeriesKept: Decodable, Sendable, Equatable {
    let planID: String
    let reason: String

    enum CodingKeys: String, CodingKey {
        case planID = "plan_id"
        case reason
    }
}

struct PlanSeriesCreated: Decodable, Sendable, Equatable {
    let planID: String
    let plannedOn: CalendarDate

    enum CodingKeys: String, CodingKey {
        case planID = "plan_id"
        case plannedOn = "planned_on"
    }
}

/// One plan the user left out to reduce the frequency once.
struct PlanSeriesSkipped: Codable, Sendable, Equatable {
    let planID: String

    enum CodingKeys: String, CodingKey {
        case planID = "plan_id"
    }
}

struct PlanSeriesApplied: Decodable, Sendable, Equatable {
    let source: PlanSeriesSourceInfo
    let change: PlanSeriesChangeInfo
    let revision: String
    let moved: [PlanSeriesMoved]
    let kept: [PlanSeriesKept]
    let created: [PlanSeriesCreated]
    /// Absent from the first contract version, so an older Worker still decodes.
    @OrAbsent var skipped: [PlanSeriesSkipped] = []
    let sourceUpdatedAt: Date
    let plans: [Plan]

    enum CodingKeys: String, CodingKey {
        case source, change, revision, moved, kept, created, skipped, plans
        case sourceUpdatedAt = "source_updated_at"
    }
}

struct PlanSeriesAppliedEnvelope: Decodable, Sendable, Equatable {
    let applied: PlanSeriesApplied
}

extension Endpoint where Response == PlanSeriesPreviewEnvelope {
    static func previewPlanSeries(_ body: PlanSeriesPreviewBody) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "plan-series", "preview"], body: try MakarraJSON.encode(body))
    }
}

extension Endpoint where Response == PlanSeriesAppliedEnvelope {
    static func applyPlanSeries(_ body: PlanSeriesApplyBody) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "plan-series", "apply"], body: try MakarraJSON.encode(body))
    }
}
