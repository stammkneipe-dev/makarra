import Foundation

/// Pure helpers for the "Diese Woche" row and the week labels of "Letzte 8 Wochen".
extension KraftStats {
    enum DayTiming: Sendable, Equatable {
        case past
        case today
        case future
    }

    /// One column of the "Diese Woche" row, Monday first.
    struct WeekDay: Sendable, Equatable, Identifiable {
        let date: CalendarDate
        /// "Mo" … "So".
        let short: String
        /// "Montag" … "Sonntag", for VoiceOver.
        let name: String
        let strength: Bool
        let bike: Bool
        let timing: DayTiming
        /// Today or later, an open plan and no strength session yet: drawn as an empty Kraft ring.
        var planned = false

        var id: CalendarDate { date }
    }

    private static let shortNames = ["Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"]
    private static let names = ["Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag"]

    /// The ISO 8601 week number of the date, as Berlin counts weeks: Monday first, week 1 holds the first Thursday.
    static func isoWeekNumber(_ date: CalendarDate) -> Int {
        var calendar = Calendar(identifier: .iso8601)
        calendar.timeZone = TimeZone(identifier: "UTC") ?? .current
        guard let day = calendar.date(from: DateComponents(year: date.year, month: date.month, day: date.day)) else { return 0 }
        return calendar.component(.weekOfYear, from: day)
    }

    static func weekLabel(_ week: WeekStat) -> String {
        "KW \(isoWeekNumber(week.weekStart))"
    }

    static func barAccessibilityLabel(_ week: WeekStat) -> String {
        let count = week.strengthSessions
        return "\(weekLabel(week)): \(count) \(count == 1 ? "Krafttraining" : "Krafttrainings")"
    }

    /// Monday to Sunday of today's ISO week, each marked with the kinds of training logged that day
    /// and, from today on, whether an open plan waits there.
    static func weekDays(_ workouts: [Workout], planned plans: [Plan] = [], today: CalendarDate) -> [WeekDay] {
        let monday = today.isoWeekStart
        return (0..<7).compactMap { offset -> WeekDay? in
            guard let date = monday.adding(days: offset) else { return nil }
            let logged = workouts.filter { $0.performedOn == date }
            let strength = logged.contains { if case .strength = $0 { true } else { false } }
            return WeekDay(
                date: date,
                short: shortNames[offset],
                name: names[offset],
                strength: strength,
                bike: logged.contains { if case .bike = $0 { true } else { false } },
                timing: date < today ? .past : date == today ? .today : .future,
                planned: date >= today && !strength && plans.contains { $0.plannedOn == date && $0.status == .planned }
            )
        }
    }

    /// One sentence for the whole row, for example "Diese Woche: Montag Kraft, Mittwoch Kraft und Rad".
    static func weekAccessibilityLabel(_ days: [WeekDay]) -> String {
        let trained = days.compactMap { day -> String? in
            switch (day.strength, day.bike, day.planned) {
            case (true, true, _): "\(day.name) Kraft und Rad"
            case (true, false, _): "\(day.name) Kraft"
            case (false, true, true): "\(day.name) Rad, Kraft geplant"
            case (false, true, false): "\(day.name) Rad"
            case (false, false, true): "\(day.name) geplant"
            case (false, false, false): nil
            }
        }
        return trained.isEmpty ? "Diese Woche: noch kein Training" : "Diese Woche: " + trained.joined(separator: ", ")
    }
}
