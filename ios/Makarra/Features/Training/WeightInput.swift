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

    static func text(for weight: Double?, locale: Locale = .current) -> String {
        guard let weight else { return "" }
        return weight.formatted(.number.grouping(.never).locale(locale))
    }
}
