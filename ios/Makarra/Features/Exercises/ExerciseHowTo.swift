import Foundation

/// The how-to content of one catalog exercise: image URLs, steps per language, and which frame
/// of the start/end animation shows at a given moment. Pure, so tests cover it without views.
struct ExerciseHowTo: Equatable, Sendable {
    enum Language: String, CaseIterable, Identifiable, Sendable {
        /// The app's language when it is neither German nor English, from `display_instructions` (ADR-019).
        case local
        case german
        case english

        var id: Self { self }

        /// Each language under its own name, like the system language picker.
        var title: String {
            switch self {
            case .local:
                let code = Self.appLanguage
                return Locale(identifier: code).localizedString(forLanguageCode: code)?.localizedCapitalized ?? code
            case .german: return "Deutsch"
            case .english: return "English"
            }
        }

        static var appLanguage: String { ExerciseName.appLanguage }

        /// The first choice on a new install: the app's language.
        static var preferred: Language {
            switch appLanguage {
            case "de": .german
            case "en": .english
            default: .local
            }
        }
    }

    /// The public R2 bucket behind Cloudflare's CDN. Images are immutable, so the URL is the cache key.
    static let imageBase = URL(string: "https://images.makarra.stammkneipe.dev")

    /// Seconds each frame stays on screen while the animation plays.
    static let frameSeconds: TimeInterval = 1.2

    let exercise: Exercise

    var imageURLs: [URL] {
        guard let base = Self.imageBase else { return [] }
        return (0..<exercise.imageCount).map { base.appending(path: exercise.id).appending(path: "\($0).jpg") }
    }

    /// Only the app's selected language and English are offered in the how-to. Other catalog
    /// languages never appear here, even when this exercise has steps in them.
    var languages: [Language] { languages(appLanguage: Language.appLanguage) }

    /// Languages that have steps for the selected app language: selected first (unless it is
    /// English), then English. A toggle only makes sense with two.
    func languages(appLanguage: String) -> [Language] {
        var options: [Language]
        switch appLanguage {
        case "en": options = [.english]
        case "de": options = [.german, .english]
        default: options = [.local, .english]
        }
        return options.filter { !steps(in: $0, appLanguage: appLanguage).isEmpty }
    }

    /// Whether the app's language has translated steps for this exercise (not just the English fallback).
    func hasTranslatedSteps(appLanguage: String) -> Bool {
        appLanguage != "en" && !steps(in: appLanguage == "de" ? .german : .local, appLanguage: appLanguage).isEmpty
    }

    private func steps(in language: Language, appLanguage: String) -> [String] {
        switch language {
        case .local:
            guard appLanguage != "de", appLanguage != "en" else { return [] }
            return localizedSteps
        case .german: return exercise.instructionsDE
        case .english: return exercise.instructions
        }
    }

    private var localizedSteps: [String] {
        // A Worker before ADR-019, or no translation: the Worker sends the English steps.
        exercise.localizedInstructions.flatMap { steps in
            steps == exercise.instructions || steps == exercise.instructionsDE ? nil : steps
        } ?? []
    }

    func steps(in language: Language) -> [String] {
        steps(in: language, appLanguage: Language.appLanguage)
    }

    /// Steps in the wanted language, or in the other offered one when that is all there is.
    func preferredSteps(in language: Language) -> (language: Language, steps: [String])? {
        preferredSteps(in: language, appLanguage: Language.appLanguage)
    }

    func preferredSteps(
        in language: Language,
        appLanguage: String,
    ) -> (language: Language, steps: [String])? {
        let offered = languages(appLanguage: appLanguage)
        let chosen = offered.contains(language) ? language : offered.first

        guard let chosen else { return nil }

        let list = steps(in: chosen, appLanguage: appLanguage)
        return list.isEmpty ? nil : (chosen, list)
    }

    /// Which image shows at `date`: alternates through all frames, one every `frameSeconds`.
    static func frame(at date: Date, count: Int) -> Int {
        guard count > 1 else { return 0 }
        let tick = Int((date.timeIntervalSinceReferenceDate / frameSeconds).rounded(.down))
        return ((tick % count) + count) % count
    }
}

/// What the detail sheet opens. Identified by the catalog id, so one sheet modifier serves every list.
struct ExerciseRef: Identifiable, Hashable, Sendable {
    let id: String
}

/// The user's choices on the detail sheet, kept on the device.
enum HowToPreference {
    static let languageKey = "howToLanguage"
    static let pausedKey = "howToAnimationPaused"
}
