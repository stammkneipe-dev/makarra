import Foundation

/// What "Konto löschen" removes and what it leaves (Guideline 5.1.1(v)). The Makarra account goes
/// at once. The stammkneipe.dev login (Ory) is shared with other apps; Kratos has no self-service
/// delete and the identity gate exposes no Kratos admin route, so support deletes it on request.
enum AccountDeletionText {
    static let supportMail = "support@stammkneipe.dev"

    static let confirmation =
        String(localized: """
        Löscht dein Makarra-Konto mit allen Sessions, Wiegungen, Übungen, Plänen, Freigaben und Tokens. \
        Daten in Apple Health bleiben dort. Dein stammkneipe.dev-Login bleibt bestehen; \
        auf Wunsch löschen wir ihn, schreib dazu an \(supportMail). \
        Zur Bestätigung die E-Mail des Kontos eingeben.
        """)

    static let loginAccountNote =
        String(localized: """
        Löscht dein Makarra-Konto sofort. Deinen stammkneipe.dev-Login verwaltest du unter \
        auth.stammkneipe.dev/settings. Auf Wunsch löschen wir ihn, schreib dazu an \(supportMail).
        """)
}
