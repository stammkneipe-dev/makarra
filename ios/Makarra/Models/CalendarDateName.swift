import Foundation

/// How a day reads in the app: "Heute", "Gestern", "Morgen", the weekday inside the current
/// week, otherwise "Mi., 2. Dez." with the year only outside the current year. Always German,
/// like every other string in the app. `description` stays the API's `YYYY-MM-DD`.
extension CalendarDate {
    enum NameStyle: Sendable {
        /// Lists, titles, cards: "Heute", "Mittwoch", "Mi., 2. Dez.".
        case abbreviated
        /// Inside a spoken sentence after a preposition: "heute", "Mittwoch", "Mittwoch, 2. Dezember".
        case spoken
    }

    /// The name relative to today in Berlin.
    func name(_ style: NameStyle = .abbreviated, now: Date = Date()) -> String {
        name(style, today: CalendarDate.today(now: now))
    }

    /// Without a `today` the absolute form with the year is the only safe answer.
    func name(_ style: NameStyle = .abbreviated, today: CalendarDate?) -> String {
        guard let today else { return absoluteName(style, withYear: true) }
        let relative: String? = switch self {
        case today: "Heute"
        case today.adding(days: -1): "Gestern"
        case today.adding(days: 1): "Morgen"
        default: nil
        }
        if let relative {
            return style == .spoken ? relative.lowercased() : relative
        }
        if isoWeekStart == today.isoWeekStart {
            return Self.german.weekdaySymbols[weekdayIndex]
        }
        return absoluteName(style, withYear: year != today.year)
    }

    private func absoluteName(_ style: NameStyle, withYear: Bool) -> String {
        guard let date = Self.german.date(from: DateComponents(year: year, month: month, day: day)) else { return description }
        let weekday = switch style {
        case .abbreviated: Self.german.shortWeekdaySymbols[weekdayIndex]
        case .spoken: Self.german.weekdaySymbols[weekdayIndex]
        }
        var format = Date.FormatStyle(locale: Self.german.locale ?? Locale(identifier: "de_DE"), calendar: Self.german, timeZone: Self.german.timeZone)
            .day()
            .month(style == .spoken ? .wide : .abbreviated)
        if withYear { format = format.year() }
        return "\(weekday), \(date.formatted(format))"
    }

    /// 0 is Sunday, as in `Calendar.weekdaySymbols`.
    private var weekdayIndex: Int {
        guard let date = Self.german.date(from: DateComponents(year: year, month: month, day: day)) else { return 0 }
        return Self.german.component(.weekday, from: date) - 1
    }

    private static let german: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = Locale(identifier: "de_DE")
        calendar.timeZone = TimeZone(identifier: "UTC") ?? .current
        return calendar
    }()
}
