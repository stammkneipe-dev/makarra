import Foundation

/// Forgiving search over the catalog. Every word of the query must appear in the name the app
/// shows (Spanish "Sentadilla"), the German, or the English name, in any order, and spelling variants people type in the gym still match:
/// "seitenheben" finds "Seitheben", "bank drücken" finds "Bankdrücken", "kurzhantel seitheben"
/// finds "Seitheben mit Kurzhanteln".
enum ExerciseSearch {
    static func filter<Row: ExerciseRow>(_ exercises: [Row], query: String) -> [Row] {
        let words = terms(query)
        guard !words.isEmpty else { return exercises }
        return exercises.filter { matches($0, words: words) }
    }

    static func matches<Row: ExerciseRow>(_ exercise: Row, query: String) -> Bool {
        let words = terms(query)
        return words.isEmpty || matches(exercise, words: words)
    }

    private static func matches<Row: ExerciseRow>(_ exercise: Row, words: [String]) -> Bool {
        let haystack = [exercise.localizedName, exercise.nameDE, exercise.name].compactMap { $0 }.map(key).joined(separator: " ")
        let joined = haystack.replacingOccurrences(of: " ", with: "")
        // Each word may sit inside a compound ("drücken" in "bankdrücken"), and the whole query
        // without spaces may match a compound ("bank drücken").
        return words.allSatisfy { haystack.contains($0) } || joined.contains(words.joined())
    }

    private static func terms(_ query: String) -> [String] {
        key(query).split(separator: " ").map(String.init)
    }

    /// Lowercased, without accents and punctuation, with German spelling variants folded.
    static func key(_ text: String) -> String {
        var folded = text
            .lowercased()
            .replacingOccurrences(of: "ß", with: "ss")
            .replacingOccurrences(of: "ä", with: "ae")
            .replacingOccurrences(of: "ö", with: "oe")
            .replacingOccurrences(of: "ü", with: "ue")
            .folding(options: [.diacriticInsensitive], locale: nil)
        folded = String(folded.map { $0.isLetter || $0.isNumber ? $0 : " " })
        for (variant, canonical) in variants {
            folded = folded.replacingOccurrences(of: variant, with: canonical)
        }
        return folded.split(separator: " ").joined(separator: " ")
    }

    /// Everyday spellings mapped to the catalog's. Applied after the umlaut folding above.
    private static let variants: [(String, String)] = [
        ("seitenheb", "seitheb"),
        ("klimmzuege", "klimmzug"),
        ("kniebeugen", "kniebeuge"),
    ]
}

/// The catalog the pickers offer: strength and cardio exercises, sorted by the name they show.
/// Bike exercises are workouts of their own and stay out.
enum ExerciseCatalog {
    static func attachable<Row: ExerciseRow>(_ exercises: [Row]) -> [Row] {
        exercises.filter { $0.kind != .bike }.sorted { $0.displayName.localizedStandardCompare($1.displayName) == .orderedAscending }
    }

    /// Own exercises first under "Eigene" (ADR-013), then catalog cardio under "Ausdauer" and strength
    /// under "Kraft"; archived ones and empty groups are left out.
    static func groups<Row: ExerciseRow>(_ exercises: [Row]) -> [(title: String, exercises: [Row])] {
        let active = exercises.filter { !$0.isArchived }
        let own = active.filter(\.isOwn)
        let cardio = active.filter { !$0.isOwn && $0.kind == .cardio }
        let strength = active.filter { !$0.isOwn && $0.kind == .strength }
        return [(String(localized: "Eigene"), own), (String(localized: "Ausdauer"), cardio), (String(localized: "Kraft"), strength)]
            .filter { !$0.1.isEmpty }
    }
}
