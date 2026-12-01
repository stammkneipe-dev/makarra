import Foundation

/// The how-to content of one catalog exercise: image URLs, steps per language, and which frame
/// of the start/end animation shows at a given moment. Pure, so tests cover it without views.
struct ExerciseHowTo: Equatable, Sendable {
    enum Language: String, CaseIterable, Identifiable, Sendable {
        case german
        case english

        var id: Self { self }

        var title: String {
            switch self {
            case .german: "Deutsch"
            case .english: "English"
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

    /// Languages that have steps. A toggle only makes sense with two.
    var languages: [Language] {
        Language.allCases.filter { !steps(in: $0).isEmpty }
    }

    func steps(in language: Language) -> [String] {
        switch language {
        case .german: exercise.instructionsDE
        case .english: exercise.instructions
        }
    }

    /// Steps in the wanted language, or in the other one when that is all there is.
    func preferredSteps(in language: Language) -> (language: Language, steps: [String])? {
        if !steps(in: language).isEmpty { return (language, steps(in: language)) }
        return languages.first.map { ($0, steps(in: $0)) }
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
