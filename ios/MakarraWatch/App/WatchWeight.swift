import Foundation

/// The weight as the watch shows and speaks it: the same text in the set field, the always-on
/// summary and VoiceOver. Hundredths are kept, so a 61.25 kg set never reads as 61.3 kg while
/// "Erledigt" sends 61.25 (#312).
enum WatchWeight {
    /// Up to two fraction digits, no trailing zeros and no grouping: "61,25 kg" in German,
    /// "61.25 kg" in English. A missing weight is body weight, distinct from an entered 0.
    static func text(_ weightKg: Double?, locale: Locale = .current) -> String {
        guard let weightKg else { return String(localized: "Körper") }
        let number = weightKg.formatted(
            .number.precision(.fractionLength(0...2)).grouping(.never).locale(locale)
        )
        return String(localized: "\(number) kg")
    }
}
