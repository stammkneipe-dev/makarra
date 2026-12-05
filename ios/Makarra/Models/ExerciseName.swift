import Foundation

/// The name an entry of a session, plan, template, program, or run shows (ADR-019).
enum ExerciseName {
    /// The language the app shows, as the Accept-Language header names it.
    static var appLanguage: String { Bundle.main.preferredLocalizations.first ?? "de" }

    /// The Worker's `exercise_display_name` for the app language; a Worker before it sends only
    /// English and German, so German is shown only when the app runs in German.
    static func shown(display: String?, german: String?, english: String, language: String = appLanguage) -> String {
        display ?? (language == "de" ? german : nil) ?? english
    }
}
