import Foundation

/// `PlanSeriesOrigin` of the plan-editing contract: the series slot that first created a plan. It is
/// additive, so an older Worker sends none, and a kind this app does not know stays readable.
enum PlanSeriesOrigin: Sendable, Equatable {
    case manual(originOn: CalendarDate, originWeekday: Int, moved: Bool)
    case routine(templateID: String, originOn: CalendarDate, originWeekday: Int, moved: Bool)
    case program(programRunID: String, originOn: CalendarDate, originWeekday: Int, moved: Bool)
    case unknown(kind: String)

    var originOn: CalendarDate? {
        switch self {
        case .manual(let on, _, _), .routine(_, let on, _, _), .program(_, let on, _, _): on
        case .unknown: nil
        }
    }

    var originWeekday: Int? {
        switch self {
        case .manual(_, let weekday, _), .routine(_, _, let weekday, _), .program(_, _, let weekday, _): weekday
        case .unknown: nil
        }
    }

    var moved: Bool {
        switch self {
        case .manual(_, _, let moved), .routine(_, _, _, let moved), .program(_, _, _, let moved): moved
        case .unknown: false
        }
    }

    /// "Programm", "Routine", "Manuell", else nothing.
    var label: String? {
        switch self {
        case .program: String(localized: "Programm")
        case .routine: String(localized: "Routine")
        case .manual: String(localized: "Manuell")
        case .unknown: nil
        }
    }
}

extension PlanSeriesOrigin: Decodable {
    private enum CodingKeys: String, CodingKey {
        case kind
        case templateID = "template_id"
        case programRunID = "program_run_id"
        case originOn = "origin_on"
        case originWeekday = "origin_weekday"
        case moved
    }

    /// Lenient on purpose: origin is additive, and a field it does not understand must not fail
    /// the whole plan.
    init(from decoder: any Decoder) {
        guard let container = try? decoder.container(keyedBy: CodingKeys.self),
              let kind = try? container.decode(String.self, forKey: .kind)
        else {
            self = .unknown(kind: "")
            return
        }
        guard let on = try? container.decode(CalendarDate.self, forKey: .originOn),
              let weekday = try? container.decode(Int.self, forKey: .originWeekday)
        else {
            self = .unknown(kind: kind)
            return
        }
        let moved = (try? container.decode(Bool.self, forKey: .moved)) ?? false
        switch kind {
        case "manual":
            self = .manual(originOn: on, originWeekday: weekday, moved: moved)
        case "routine":
            guard let id = try? container.decode(String.self, forKey: .templateID) else {
                self = .unknown(kind: kind)
                return
            }
            self = .routine(templateID: id, originOn: on, originWeekday: weekday, moved: moved)
        case "program":
            guard let id = try? container.decode(String.self, forKey: .programRunID) else {
                self = .unknown(kind: kind)
                return
            }
            self = .program(programRunID: id, originOn: on, originWeekday: weekday, moved: moved)
        default:
            self = .unknown(kind: kind)
        }
    }
}

extension PlanSeriesOrigin: Encodable {
    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .unknown(let kind):
            try container.encode(kind, forKey: .kind)
        case .manual(let on, let weekday, let moved):
            try container.encode("manual", forKey: .kind)
            try container.encode(on, forKey: .originOn)
            try container.encode(weekday, forKey: .originWeekday)
            try container.encode(moved, forKey: .moved)
        case .routine(let id, let on, let weekday, let moved):
            try container.encode("routine", forKey: .kind)
            try container.encode(id, forKey: .templateID)
            try container.encode(on, forKey: .originOn)
            try container.encode(weekday, forKey: .originWeekday)
            try container.encode(moved, forKey: .moved)
        case .program(let id, let on, let weekday, let moved):
            try container.encode("program", forKey: .kind)
            try container.encode(id, forKey: .programRunID)
            try container.encode(on, forKey: .originOn)
            try container.encode(weekday, forKey: .originWeekday)
            try container.encode(moved, forKey: .moved)
        }
    }
}
