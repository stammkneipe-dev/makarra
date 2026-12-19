import Foundation

/// Tracker form fields: blank is optional, malformed or out-of-range text is an error shown
/// before submit instead of being silently dropped (#42).
enum TrackerInput {
    enum Parsed<Value: Equatable>: Equatable {
        case empty
        case value(Value)
        case invalid

        var value: Value? {
            if case .value(let value) = self { return value }
            return nil
        }
    }

    /// `distance_km`: a comma or dot decimal, 0 to 500 km.
    static func kilometers(_ text: String) -> Parsed<Double> {
        switch WeightInput.parse(text) {
        case .empty: .empty
        case .value(let value): .value(value)
        case .invalid: .invalid
        }
    }

    /// `distance_m`: whole meters, 0 to 100 000. Spaces may group digits ("1 500").
    static func meters(_ text: String) -> Parsed<Int> {
        wholeNumber(text, range: 0...100_000)
    }

    /// `kcal`: a whole number, 0 to 10 000. Spaces may group digits ("1 500").
    static func kcal(_ text: String) -> Parsed<Int> {
        wholeNumber(text, range: 0...10_000)
    }

    private static func wholeNumber(_ text: String, range: ClosedRange<Int>) -> Parsed<Int> {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return .empty }
        let compact = trimmed.filter { !$0.isWhitespace }
        let digitsOnly = !compact.isEmpty && compact.allSatisfy { character in
            character.unicodeScalars.allSatisfy { (48...57).contains($0.value) }
        }
        guard digitsOnly, let value = Int(compact), range.contains(value) else { return .invalid }
        return .value(value)
    }
}
