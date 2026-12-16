import Foundation

/// Pure helpers behind the training heatmap and the monthly recap: the calendar columns of a
/// window, month headers, and the month's totals. Both views draw what these return.
extension KraftStats {
    /// One day cell of the calendar. Rest days have level 0 and no sessions.
    struct HeatDay: Identifiable, Equatable, Sendable {
        let date: CalendarDate
        let level: Int
        let sessions: Int
        let strength: Bool
        let bike: Bool
        let swim: Bool

        var id: CalendarDate { date }
    }

    /// One Monday-first column; a nil entry is a day outside the window.
    struct HeatWeek: Identifiable, Equatable, Sendable {
        let weekStart: CalendarDate
        let days: [HeatDay?]

        var id: CalendarDate { weekStart }
    }

    /// The window as calendar columns, Monday first, oldest left. A day without training is a
    /// level-0 cell, so the grid is a real calendar and not only the trained days.
    static func heatWeeks(days: [TrainingDay], from: CalendarDate, to: CalendarDate) -> [HeatWeek] {
        var byDate: [CalendarDate: TrainingDay] = [:]
        for day in days { byDate[day.performedOn] = day }

        var weeks: [HeatWeek] = []
        var start = from.isoWeekStart
        while start <= to {
            var column: [HeatDay?] = []
            for offset in 0..<7 {
                guard let date = start.adding(days: offset), date >= from, date <= to else {
                    column.append(nil)
                    continue
                }
                let day = byDate[date]
                column.append(
                    HeatDay(
                        date: date,
                        level: day?.level ?? 0,
                        sessions: day?.sessions ?? 0,
                        strength: (day?.strengthSessions ?? 0) > 0,
                        bike: (day?.bikeSessions ?? 0) > 0,
                        swim: (day?.swimSessions ?? 0) > 0
                    )
                )
            }
            weeks.append(HeatWeek(weekStart: start, days: column))
            guard let next = start.adding(days: 7) else { break }
            start = next
        }
        return weeks
    }

    /// A month header above the calendar: the column it starts in and its short name.
    struct HeatMonth: Identifiable, Equatable, Sendable {
        let week: Int
        let name: String

        var id: Int { week }
    }

    /// Column index and name where a month first appears, for the header row. One mark per column:
    /// a month starting mid-week is labelled with the next column, so labels never overlap.
    static func heatMonths(_ weeks: [HeatWeek], locale: Locale = .current) -> [HeatMonth] {
        var lastMonth = 0
        var marks: [HeatMonth] = []
        for (index, week) in weeks.enumerated() {
            guard let first = week.days.compactMap(\.self).first, first.date.month != lastMonth else { continue }
            lastMonth = first.date.month
            marks.append(HeatMonth(week: index, name: monthName(first.date.month, locale)))
        }
        return marks
    }

    /// "Nov", "Dez": the short month name in the device language.
    static func monthName(_ month: Int, _ locale: Locale = .current) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = locale
        let names = calendar.shortMonthSymbols
        return (1...names.count).contains(month) ? names[month - 1] : "\(month)"
    }

    /// "Dezember 2026": the wide month name and the year.
    static func monthTitle(_ month: CalendarDate, _ locale: Locale = .current) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = locale
        let names = calendar.monthSymbols
        let name = (1...names.count).contains(month.month) ? names[month.month - 1] : "\(month.month)"
        return "\(name) \(month.year)"
    }

    /// First and last day of the month that contains the date.
    static func monthRange(of date: CalendarDate) -> (from: CalendarDate, to: CalendarDate)? {
        guard let first = CalendarDate(year: date.year, month: date.month, day: 1) else { return nil }
        let next = date.month == 12
            ? CalendarDate(year: date.year + 1, month: 1, day: 1)
            : CalendarDate(year: date.year, month: date.month + 1, day: 1)
        guard let next, let last = next.adding(days: -1) else { return nil }
        return (first, last)
    }

    /// Longest run of consecutive training days inside the month, ignoring the rest of the year.
    static func longestStreak(_ days: [TrainingDay], in month: CalendarDate) -> Int {
        let dates = days
            .map(\.performedOn)
            .filter { $0.year == month.year && $0.month == month.month }
            .sorted()
        var longest = 0
        var run = 0
        var previous: CalendarDate?
        for date in dates {
            if let previous, previous.adding(days: 1) == date {
                run += 1
            } else {
                run = 1
            }
            longest = max(longest, run)
            previous = date
        }
        return longest
    }
}

/// The numbers on the monthly recap card, all from the month's training days.
struct MonthlyRecap: Equatable, Sendable {
    /// The first of the month.
    let month: CalendarDate
    let sessions: Int
    let strength: Int
    let bike: Int
    let swim: Int
    let activeDays: Int
    let minutes: Int
    let longestStreak: Int

    static func from(days: [TrainingDay], month: CalendarDate) -> MonthlyRecap {
        let inMonth = days.filter { $0.performedOn.year == month.year && $0.performedOn.month == month.month }
        return MonthlyRecap(
            month: month,
            sessions: inMonth.reduce(0) { $0 + $1.sessions },
            strength: inMonth.reduce(0) { $0 + $1.strengthSessions },
            bike: inMonth.reduce(0) { $0 + $1.bikeSessions },
            swim: inMonth.reduce(0) { $0 + $1.swimSessions },
            activeDays: inMonth.count,
            minutes: inMonth.reduce(0) { $0 + $1.minutes },
            longestStreak: KraftStats.longestStreak(days, in: month)
        )
    }

    /// "Dezember 2026".
    func title(_ locale: Locale = .current) -> String {
        KraftStats.monthTitle(month, locale)
    }

    /// The month's columns for the small calendar on the card.
    func heatWeeks(_ days: [TrainingDay]) -> [KraftStats.HeatWeek] {
        guard let range = KraftStats.monthRange(of: month) else { return [] }
        return KraftStats.heatWeeks(days: days, from: range.from, to: range.to)
    }
}
