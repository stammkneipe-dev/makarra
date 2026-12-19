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

    static func parse(_ text: String, locale: Locale = .current) -> Parsed {
        if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return .empty }
        guard let value = normalizedNumber(text), range.contains(value) else { return .invalid }
        return .value(value)
    }

    /// Locale-aware numeric text from any decimal digit script and decimal/grouping separators,
    /// returning a finite number or nil for text that is not a number (#53). A trailing decimal
    /// separator is kept as a half-typed number.
    static func normalizedNumber(_ text: String) -> Double? {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        var ascii = ""
        var decimalSeen = false
        for character in trimmed {
            // Any script's decimal digits (Arabic-Indic, extended Arabic-Indic, Western) become ASCII.
            if character.unicodeScalars.allSatisfy({ CharacterSet.decimalDigits.contains($0) }),
               let digit = character.wholeNumberValue {
                ascii.append(String(digit))
            } else if character == "," || character == "." || character == "\u{066B}" {
                guard !decimalSeen else { return nil }
                decimalSeen = true
                ascii.append(".")
            } else if character == " " || character == "\u{00A0}" || character == "\u{202F}"
                || character == "'" || character == "\u{066C}" || character == "_" {
                continue
            } else {
                return nil
            }
        }
        if ascii.hasSuffix(".") { ascii.removeLast() }
        guard !ascii.isEmpty, let value = Double(ascii), value.isFinite else { return nil }
        return value
    }

    /// Range shown when a typed weight is rejected (#41).
    static var rangeMessage: String { String(localized: "Gewicht muss zwischen 0 und 500 kg liegen.") }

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
