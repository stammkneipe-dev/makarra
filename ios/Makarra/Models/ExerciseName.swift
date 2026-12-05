import Foundation

/// The name an exercise or entry shows in the app's language (ADR-019).
enum ExerciseName {
    /// The language the app shows, as the Accept-Language header names it.
    static var appLanguage: String { Bundle.main.preferredLocalizations.first ?? "de" }

    /// The Worker's `display_name` / `exercise_display_name` for the app language; a Worker before
    /// ADR-019 sends only English and German, so German is shown only when the app runs in German.
    static func shown(display: String?, german: String?, english: String, language: String = appLanguage) -> String {
        display ?? (language == "de" ? german : nil) ?? english
    }

    /// Shows the English catalog name underneath only when the displayed title differs from it.
    static func englishSubtitle(for shown: String, english: String) -> String? {
        shown == english ? nil : english
    }
}
