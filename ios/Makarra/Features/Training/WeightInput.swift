import Foundation

/// The weight field's text, parsed on every keystroke so a set checked off with the keyboard still
/// open keeps its weight. Accepts a comma or a dot, matching the German decimal pad.
enum WeightInput {
    enum Parsed: Equatable {
        case empty
        case value(Double)
        case invalid
    }

    /// The bounds `POST /api/sessions` accepts for `weight_kg`.
    static let range = 0.0...500.0

    static func parse(_ text: String) -> Parsed {
        var trimmed = text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")
        if trimmed.hasSuffix(".") { trimmed.removeLast() }
        guard !trimmed.isEmpty else { return .empty }
        guard let value = Double(trimmed), range.contains(value) else { return .invalid }
        return .value(value)
    }

    /// The step of the weight buttons, and the small one in the set's menu (#125). A flat 1 kg on
    /// every device and exercise; a weight like 61,25 keeps its fraction.
    static let step = 1.0
    static let smallStep = 0.5

    /// `weight` moved by `delta`, an empty field counting as 0, kept inside `range`. Rounded to
    /// hundredths, so repeated taps never show float noise like 62.499999.
    static func stepped(_ weight: Double?, by delta: Double) -> Double {
        let raw = ((weight ?? 0) + delta) * 100
        return min(max(raw.rounded() / 100, range.lowerBound), range.upperBound)
    }

    static func text(for weight: Double?, locale: Locale = .current) -> String {
        guard let weight else { return "" }
        return weight.formatted(.number.grouping(.never).locale(locale))
    }
}
