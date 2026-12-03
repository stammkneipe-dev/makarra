import Foundation

/// Pure helpers for the estimated one-rep max (Epley, ADR-011).
extension KraftStats {
    /// Which series the progression chart plots.
    enum ProgressMetric: String, Sendable, CaseIterable, Identifiable {
        case heaviest
        case e1rm

        var id: String { rawValue }

        var label: String {
            switch self {
            case .heaviest: String(localized: "Schwerster Satz")
            case .e1rm: String(localized: "Geschätztes 1RM")
            }
        }
    }

    static func kilograms(_ value: Double, locale: Locale = .current) -> String {
        value.formatted(.number.precision(.fractionLength(0...1)).grouping(.never).locale(locale))
    }

    /// "84 kg".
    static func e1rmText(_ kilogramsValue: Double, locale: Locale = .current) -> String {
        let weight = kilograms(kilogramsValue, locale: locale)
        return String(localized: "\(weight) kg", locale: locale)
    }

    /// "aus 70 kg × 6".
    static func e1rmSource(weightKg: Double, reps: Int, locale: Locale = .current) -> String {
        let weight = kilograms(weightKg, locale: locale)
        return String(localized: "aus \(weight) kg × \(reps)", locale: locale)
    }

    /// "1RM geschätzt 84 kg" for the progression list, nil without an estimate.
    static func lastE1rm(_ progress: ExerciseProgress, locale: Locale = .current) -> String? {
        guard let value = progress.lastE1rmKg else { return nil }
        let weight = kilograms(value, locale: locale)
        return String(localized: "1RM geschätzt \(weight) kg", locale: locale)
    }

    /// The value one point plots for the metric; nil drops it from that series.
    static func value(_ point: ProgressPoint, metric: ProgressMetric) -> Double? {
        switch metric {
        case .heaviest: point.weightKg
        case .e1rm: point.e1rmKg
        }
    }
}
