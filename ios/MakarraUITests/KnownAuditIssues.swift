/// What the audit finds today that needs more than an accessibility modifier to fix (#204), by
/// screen and audit type. Listed types are follow-ups unless a comment accepts them: remove a
/// line when its fix lands. Any other type on a screen fails the test. Per element would be
/// stricter, but the audit reports some nodes without a label and labels move with scrolling.
enum KnownAuditIssues {
    static func key(screen: String, type: UInt64) -> String {
        "\(screen)|\(type)"
    }

    static let all: Set<String> = [
        // contrast: the app's tokens pass since #238 (ProjectTests checks them). Left are two causes.
        // Real: plain `Section("…")` headers in the system's secondary grey, 3.25:1 on paper ("Profil",
        // "Training", "Heute", exercise names in the live workout, "Wiegungen", "Fahrten", "Schwimmen"),
        // the ContentUnavailableView description on Kraft leer (3.6:1), and the system red of
        // "Verwerfen" on the glass toolbar (3.5:1). Accepted for good: system colours stay system
        // colours, and Increase Contrast in the iOS accessibility settings raises them.
        // Glass: text measured against the blurred backdrop, not its own fill: white on the kraftFill
        // glassProminent buttons ("Anmelden", "Training planen", the "Satz erledigt" subtitle), the
        // glass toolbar item "Bearbeiten" (5.6:1 in a screenshot), and rows scrolled under the tab bar
        // or the floating button (weekday letters, "Eigene Übungen", the settings footer, "8 WH", "kg").
        "Einstellungen|1",
        "Kraft leer|1",
        "Kraft live|1",
        "Kraft live AX XXXL|1",
        "Login|1",
        "Tracking Gewicht|1",
        "Tracking Rad|1",
        "Tracking Schwimmen|1",
        "Training|1",
        // elementDetection: Text inside system alerts and a settings footer the audit cannot attribute.
        "Beenden bestätigen|2",
        "Einstellungen|2",
        // hitRegion: SwiftUI nodes under 44 pt without an element: the reps stepper (32 pt) and set label.
        "Kraft live|4",
        "Kraft live AX XXXL|4",
        // dynamicType: typeRole fonts, system alert labels, and the floating bar capped at accessibility2.
        // Switching typeRole to text-style fonts did not clear them (tried in #204).
        "Beenden bestätigen|65536",
        "Einstellungen|65536",
        "Kraft leer|65536",
        "Kraft live|65536",
        "Kraft live AX XXXL|65536",
        "Tracking Gewicht|65536",
        "Tracking Rad|65536",
        "Tracking Schwimmen|65536",
        "Training|65536",
        // textClipped: lineLimit(1) titles and labels.
        "Einstellungen|131072",
        "Kraft leer|131072",
        "Kraft live|131072",
        "Kraft live AX XXXL|131072",
        "Login|131072",
        "Tracking Gewicht|131072",
        "Tracking Rad|131072",
        "Tracking Schwimmen|131072",
        "Verlauf|131072",
    ]
}
