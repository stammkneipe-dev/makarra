import Foundation

/// How a day reads in the app: "Heute", "Gestern", "Morgen", the weekday inside the current
/// week, otherwise "Mi., 2. Dez." with the year only outside the current year. Words and order
/// follow `locale` (issue #52): "Today", "Wed, Dec 2" in English, "Hoy", "mié, 2 dic" in Spanish.
/// `description` stays the API's `YYYY-MM-DD`.
extension CalendarDate {
    enum NameStyle: Sendable {
        /// Lists, titles, cards: "Heute", "Mittwoch", "Mi., 2. Dez.".
        case abbreviated
        /// Inside a spoken sentence after a preposition: "heute", "Mittwoch", "Mittwoch, 2. Dezember".
        case spoken
    }

    /// The name relative to today in Berlin.
    func name(_ style: NameStyle = .abbreviated, now: Date = Date(), locale: Locale = .current) -> String {
        name(style, today: CalendarDate.today(now: now), locale: locale)
    }

    /// Without a `today` the absolute form with the year is the only safe answer.
    func name(_ style: NameStyle = .abbreviated, today: CalendarDate?, locale: Locale = .current) -> String {
        let calendar = Self.calendar(locale)
        guard let today else { return absoluteName(style, withYear: true, calendar: calendar) }
        let offset: Int? = switch self {
        case today: 0
        case today.adding(days: -1): -1
        case today.adding(days: 1): 1
        default: nil
        }
        if let offset {
            return Self.relative(offset, style: style, calendar: calendar)
        }
        if isoWeekStart == today.isoWeekStart {
            return Self.leading(calendar.weekdaySymbols[weekdayIndex(calendar)], style: style, locale: locale)
        }
        return absoluteName(style, withYear: year != today.year, calendar: calendar)
    }

    private func absoluteName(_ style: NameStyle, withYear: Bool, calendar: Calendar) -> String {
        guard let date = calendar.date(from: DateComponents(year: year, month: month, day: day)) else { return description }
        let locale = calendar.locale ?? .current
        let weekday = switch style {
        case .abbreviated: calendar.shortWeekdaySymbols[weekdayIndex(calendar)]
        case .spoken: calendar.weekdaySymbols[weekdayIndex(calendar)]
        }
        var format = Date.FormatStyle(locale: locale, calendar: calendar, timeZone: calendar.timeZone)
            .day()
            .month(style == .spoken ? .wide : .abbreviated)
        if withYear { format = format.year() }
        return "\(Self.leading(weekday, style: style, locale: locale)), \(date.formatted(format))"
    }

    /// "Heute" / "heute", "Yesterday" / "yesterday", "Mañana" / "mañana", from Foundation's own words.
    private static func relative(_ days: Int, style: NameStyle, calendar: Calendar) -> String {
        let formatter = RelativeDateTimeFormatter()
        formatter.calendar = calendar
        formatter.locale = calendar.locale
        formatter.dateTimeStyle = .named
        formatter.formattingContext = style == .spoken ? .middleOfSentence : .beginningOfSentence
        return formatter.localizedString(from: DateComponents(day: days))
    }

    /// A list title starts with a capital even where weekdays are lower case ("miércoles" → "Miércoles").
    private static func leading(_ text: String, style: NameStyle, locale: Locale) -> String {
        guard style == .abbreviated, let first = text.first else { return text }
        return String(first).uppercased(with: locale) + text.dropFirst()
    }

    /// 0 is Sunday, as in `Calendar.weekdaySymbols`.
    private func weekdayIndex(_ calendar: Calendar) -> Int {
        guard let date = calendar.date(from: DateComponents(year: year, month: month, day: day)) else { return 0 }
        return calendar.component(.weekday, from: date) - 1
    }

    private static func calendar(_ locale: Locale) -> Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = locale
        calendar.timeZone = TimeZone(identifier: "UTC") ?? .current
        return calendar
    }
}
