import Foundation

/// How a cardio interval reads everywhere: "5:00 · Stufe 3" instead of "8 × 60 kg" (ADR-005).
enum CardioFormat {
    /// "5:00", "12:30", or "1:05:00" from an hour on.
    static func duration(_ seconds: Int) -> String {
        let clamped = max(0, seconds)
        let hours = clamped / 3600
        let minutes = clamped % 3600 / 60
        let rest = clamped % 60
        return hours > 0
            ? "\(hours):\(twoDigits(minutes)):\(twoDigits(rest))"
            : "\(minutes):\(twoDigits(rest))"
    }

    static func level(_ level: Int) -> String { String(localized: "Stufe \(level)") }

    /// "1,2 km" from 1000 m on, "800 m" below.
    static func distance(_ meters: Int, locale: Locale = .current) -> String {
        guard meters >= 1000 else { return "\(meters) m" }
        return (Double(meters) / 1000).formatted(.number.precision(.fractionLength(0...2)).locale(locale)) + " km"
    }

    /// Duration, then level and distance when they are set.
    static func interval(_ interval: CardioInterval, locale: Locale = .current) -> String {
        var parts = [duration(interval.durationS)]
        if let level = interval.level { parts.append(Self.level(level)) }
        if let meters = interval.distanceM { parts.append(distance(meters, locale: locale)) }
        return parts.joined(separator: " · ")
    }

    private static func twoDigits(_ value: Int) -> String {
        value < 10 ? "0\(value)" : "\(value)"
    }
}
