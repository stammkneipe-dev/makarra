import SwiftUI

/// Speaks a short line when VoiceOver runs, e.g. "Weiter mit B1 Rudern" inside a superset round.
@MainActor
enum VoiceOverAnnouncer {
    static func post(_ text: String) {
        AccessibilityNotification.Announcement(text).post()
    }
}
