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
        let swim: Bool
        let timing: DayTiming
        /// Today or later, an open plan and no strength session yet: drawn as an empty Kraft ring.
        var planned = false

        var id: CalendarDate { date }
    }

    private static let shortNames = [
        String(localized: "Mo"), String(localized: "Di"), String(localized: "Mi"), String(localized: "Do"),
        String(localized: "Fr"), String(localized: "Sa"), String(localized: "So"),
    ]
    private static let names = [
        String(localized: "Montag"), String(localized: "Dienstag"), String(localized: "Mittwoch"),
        String(localized: "Donnerstag"), String(localized: "Freitag"), String(localized: "Samstag"), String(localized: "Sonntag"),
    ]

    /// The ISO 8601 week number of the date, as Berlin counts weeks: Monday first, week 1 holds the first Thursday.
    static func isoWeekNumber(_ date: CalendarDate) -> Int {
        var calendar = Calendar(identifier: .iso8601)
        calendar.timeZone = TimeZone(identifier: "UTC") ?? .current
        guard let day = calendar.date(from: DateComponents(year: date.year, month: date.month, day: date.day)) else { return 0 }
        return calendar.component(.weekOfYear, from: day)
    }

    static func weekLabel(_ week: WeekStat) -> String {
        String(localized: "KW \(isoWeekNumber(week.weekStart))")
    }

    static func barAccessibilityLabel(_ week: WeekStat) -> String {
        let count = week.strengthSessions
        return "\(weekLabel(week)): \(String(localized: "\(count) Krafttrainings"))"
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
                swim: logged.contains { if case .swim = $0 { true } else { false } },
                timing: date < today ? .past : date == today ? .today : .future,
                planned: date >= today && !strength && plans.contains { $0.plannedOn == date && $0.status == .planned }
            )
        }
    }

    /// One sentence for the whole row, for example "Diese Woche: Montag Kraft, Mittwoch Kraft und Rad".
    static func weekAccessibilityLabel(_ days: [WeekDay]) -> String {
        let trained = days.compactMap { day -> String? in
            if day.swim {
                let kinds: [String] = [
                    day.strength ? String(localized: "Kraft") : nil,
                    day.bike ? String(localized: "Rad") : nil,
                    String(localized: "Schwimmen"),
                ].compactMap { $0 }
                let list = kinds.joined(separator: ", ")
                return day.planned
                    ? String(localized: "\(day.name) \(list), Kraft geplant")
                    : "\(day.name) \(list)"
            }
            switch (day.strength, day.bike, day.planned) {
            case (true, true, _): return String(localized: "\(day.name) Kraft und Rad")
            case (true, false, _): return String(localized: "\(day.name) Kraft")
            case (false, true, true): return String(localized: "\(day.name) Rad, Kraft geplant")
            case (false, true, false): return String(localized: "\(day.name) Rad")
            case (false, false, true): return String(localized: "\(day.name) geplant")
            case (false, false, false): return nil
            }
        }
        return trained.isEmpty
            ? String(localized: "Diese Woche: noch kein Training")
            : String(localized: "Diese Woche: \(trained.joined(separator: ", "))")
    }
}
