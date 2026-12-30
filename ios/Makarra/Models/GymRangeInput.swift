import Foundation

/// A text field may be empty or mid-edit. Never submit the last valid number in its place.
struct GymRangeInput: Identifiable, Equatable {
    let id = UUID()
    var lower: String
    var upper: String
    var step: String

    init(_ range: WeightRange, locale: Locale) {
        let format = FloatingPointFormatStyle<Double>.number
            .locale(locale).grouping(.never).precision(.fractionLength(0...16))
        lower = range.minKg.formatted(format)
        upper = range.maxKg.formatted(format)
        step = range.stepKg.formatted(format)
    }

    var parsed: WeightRange? {
        guard let min = number(lower), let max = number(upper), let step = number(step) else { return nil }
        return WeightRange(minKg: min, maxKg: max, stepKg: step)
    }

    var issue: String? {
        guard let parsed else { return String(localized: "Gib alle drei Werte in kg ein.") }
        return WeightRangeRules.issue(parsed).map(WeightRangeRules.message)
    }

    private func number(_ input: String) -> Double? {
        var normalized = ""
        for character in input.trimmingCharacters(in: .whitespacesAndNewlines) {
            switch character {
            case ".", ",", "٫": normalized.append(".")
            default:
                guard character.isNumber, let digit = character.wholeNumberValue, (0...9).contains(digit) else { return nil }
                normalized += String(digit)
            }
        }
        guard !normalized.hasSuffix("."), let value = Double(normalized), value.isFinite else { return nil }
        return value
    }
}