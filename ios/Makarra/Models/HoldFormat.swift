import Foundation

/// How a time set reads (ADR-016): "30 s" for a plank instead of "30 WH".
enum HoldFormat {
    /// The target stepper of a time set moves in 5 s; the API allows 1 s to 10 h.
    static let step = 5
    static let range = 5...36_000
    /// A new time set, and a plank an old app sent as 1 rep.
    static let starter = 30

    /// "45 s" below a minute, "1:30 min" from one on, "1:05:00 h" from an hour.
    static func duration(_ seconds: Int) -> String {
        let clamped = max(0, seconds)
        guard clamped >= 60 else { return "\(clamped) s" }
        return CardioFormat.duration(clamped) + (clamped >= 3600 ? " h" : " min")
    }

    /// "30 s", or "30 s · 10 kg" with a plate.
    static func hold(seconds: Int, weightKg: Double?, locale: Locale = .current) -> String {
        guard let weightKg, weightKg > 0 else { return duration(seconds) }
        return duration(seconds) + " · " + LogFormat.loadKg(weightKg, locale: locale)
    }
}
