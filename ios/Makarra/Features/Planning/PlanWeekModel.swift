import Foundation
import Observation

/// One Monday-to-Sunday window in the Plan tab. The week is pure date arithmetic so paging and
/// the "back to this week" jump can be checked without a view.
struct PlanWeek: Equatable, Sendable {
    let start: CalendarDate

    static func containing(_ date: CalendarDate) -> PlanWeek {
        PlanWeek(start: date.isoWeekStart)
    }

    var end: CalendarDate { start.adding(days: 6) ?? start }

    var days: [CalendarDate] { (0..<7).compactMap { start.adding(days: $0) } }

    func contains(_ date: CalendarDate) -> Bool { days.contains(date) }

    /// The week as people read dates: "14.–20. Dezember 2026" in German, with the month and year
    /// written once where the locale allows it. Foundation's interval formatter owns the locale
    /// rules, including a week that crosses a month or a year.
    func rangeLabel(locale: Locale = .current) -> String {
        let timeZone = CalendarDate.berlin
        guard let from = start.noon(in: timeZone), let to = end.noon(in: timeZone) else {
            return "\(start.description) – \(end.description)"
        }
        let formatter = DateIntervalFormatter()
        formatter.locale = locale
        formatter.timeZone = timeZone
        formatter.dateStyle = .long
        formatter.timeStyle = .none
        return formatter.string(from: from, to: to)
    }

    func shifting(by weeks: Int) -> PlanWeek {
        PlanWeek(start: start.adding(days: weeks * 7)?.isoWeekStart ?? start)
    }

    /// The date for an ISO weekday chip, 1 = Monday.
    func date(for weekday: Weekday) -> CalendarDate? {
        start.adding(days: weekday.rawValue - 1)
    }

    func weekday(of date: CalendarDate) -> Weekday? {
        guard let index = days.firstIndex(of: date) else { return nil }
        return Weekday(rawValue: index + 1)
    }
}

/// Reads one Plan week from the existing plans API. It owns no training state: starting,
/// skipping and deleting stay with `TrainingModel`. `week` is nil until a real calendar day
/// resolves it; no placeholder date is ever shown or requested.
@MainActor
@Observable
final class PlanWeekModel {
    enum Phase: Equatable {
        case loading
        case loaded
        case failed(APIError)
    }

    private(set) var week: PlanWeek?
    private(set) var plans: [Plan] = []
    private(set) var phase: Phase = .loading

    @ObservationIgnored private let app: LoginState

    init(app: LoginState, week: PlanWeek? = nil) {
        self.app = app
        self.week = week
    }

    func plans(on day: CalendarDate) -> [Plan] {
        plans.filter { $0.plannedOn == day }
    }

    func load() async {
        if week == nil {
            guard let today = CalendarDate.today(now: Date()) else {
                phase = .failed(.invalidRequest("no calendar date"))
                return
            }
            week = PlanWeek.containing(today)
        }
        guard let week else { return }
        do {
            plans = try await app.send(.plans(from: week.start, to: week.end)).plans
            phase = .loaded
        } catch {
            phase = .failed(error)
        }
    }

    func show(_ next: PlanWeek) async {
        guard next != week else { return }
        week = next
        phase = .loading
        await load()
    }
}
