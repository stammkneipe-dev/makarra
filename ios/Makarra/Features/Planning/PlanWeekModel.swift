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
/// resolves it; no placeholder date is ever shown or requested. Only the latest load may write
/// `plans` or `phase`, so a slow answer cannot win over a newer week.
@MainActor
@Observable
final class PlanWeekModel {
    enum Phase: Equatable {
        case loading
        case loaded
        case failed(APIError)
    }

    private(set) var week: PlanWeek?
    /// The chosen day. A load never touches it; only a tap or a week change does, synchronously.
    private(set) var selected: CalendarDate?
    private(set) var plans: [Plan] = []
    private(set) var phase: Phase = .loading

    @ObservationIgnored private let fetch: (CalendarDate, CalendarDate) async throws -> [Plan]
    /// Counts loads; a result is applied only when it still belongs to the newest one.
    @ObservationIgnored private var generation = 0

    init(week: PlanWeek? = nil, fetch: @escaping (CalendarDate, CalendarDate) async throws -> [Plan]) {
        self.week = week
        self.fetch = fetch
    }

    convenience init(app: LoginState, week: PlanWeek? = nil) {
        self.init(week: week) { from, to in
            try await app.send(.plans(from: from, to: to)).plans
        }
    }

    func plans(on day: CalendarDate) -> [Plan] {
        plans.filter { $0.plannedOn == day }
    }

    func select(_ day: CalendarDate?) {
        selected = day
    }

    /// Switches the week and the selected day at once, before any network work starts. The view
    /// then calls `load()`.
    func show(_ next: PlanWeek, today: CalendarDate?) {
        guard next != week else { return }
        week = next
        selected = next.contains(today ?? next.start) ? (today ?? next.start) : next.start
        phase = .loading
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
        generation += 1
        let request = generation
        do {
            let plans = try await fetch(week.start, week.end)
            guard request == generation, self.week == week else { return }
            self.plans = plans
            phase = .loaded
        } catch let error as APIError {
            guard request == generation, self.week == week else { return }
            phase = .failed(error)
        } catch {
            guard request == generation, self.week == week else { return }
            phase = .failed(.invalidRequest(error.localizedDescription))
        }
    }
}
