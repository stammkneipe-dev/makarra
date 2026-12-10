import SwiftUI

/// The in-context message before the system Health sheet, shown above a list until the scope is
/// connected. Guideline 5.1.1(iv): the button stays neutral, and the row has no second action.
/// Tapping it always continues into the system permission sheet.
struct HealthConnectRow: View {
    let text: String
    let connect: () async -> Void
    @State private var asking = false
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    /// Separate from the Live Activity's "Weiter" ("Next"). English is Continue, Spanish Continuar.
    static let continueButton = LocalizedStringResource(
        "health.permission.continue",
        defaultValue: "Weiter",
        comment: "Button on the message before the system Health permission sheet. Neutral: Continue or Weiter. Never Allow, Connect, or Grant."
    )

    var body: some View {
        Section {
            Button {
                asking = true
                Task {
                    await connect()
                    asking = false
                }
            } label: {
                // At accessibility sizes the heart goes above the text, which gets the full width (#238).
                if dynamicTypeSize.isAccessibilitySize {
                    VStack(alignment: .leading, spacing: Theme.Space.row) {
                        heart
                        texts
                    }
                } else {
                    Label { texts } icon: { heart }
                }
            }
            .disabled(asking)
        }
        .listRowBackground(Color.surface)
    }

    private var texts: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            Text(text)
                .typeRole(.body)
                .foregroundStyle(Color.ink)
                .multilineTextAlignment(.leading)
            Text(Self.continueButton)
                .typeRole(.body)
                .foregroundStyle(Color.stahl)
        }
    }

    private var heart: some View {
        Image(systemName: "heart.fill")
            .foregroundStyle(Color.danger)
            .accessibilityHidden(true)
    }
}

/// What the Health sheet will ask for, in the words of `SystemHealthStore.requestAccess`.
enum HealthPermissionCopy {
    /// Workouts: read workouts and swimming distance, write strength workouts.
    static let workouts = String(localized: "Makarra liest Radfahrten und Schwimmen aus Apple Health, inklusive Schwimmdistanz, und speichert beendete Krafttrainings dort.")
    /// Body mass: read and write body weight.
    static let bodyMass = String(localized: "Makarra liest dein Körpergewicht aus Apple Health, zum Beispiel von der Waage, und speichert Wiegungen aus der App dort.")
}

/// Einstellungen → Apple Health: what is connected, a way to stop, and the system settings.
struct HealthSettingsSection: View {
    let health: HealthSync
    @Environment(\.openURL) private var openURL
    @State private var revision = 0

    var body: some View {
        Section {
            if health.isAvailable {
                row(String(localized: "Fahrten, Schwimmen und Krafttrainings"), scope: .workouts)
                row(String(localized: "Körpergewicht"), scope: .bodyMass)
                if let url = URL(string: "x-apple-health://") {
                    Button("Health-App öffnen") { openURL(url) }
                }
            } else {
                Text("Apple Health ist auf diesem Gerät nicht verfügbar.")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
            }
        } header: {
            Text("Apple Health")
        } footer: {
            Text("Verbinden auf den Seiten Rad, Schwimmen und Gewicht. Welche Daten die App lesen und schreiben darf, regelst du in der Health-App unter Profil → Apps.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .listRowBackground(Color.surface)
        .id(revision)
    }

    private func row(_ title: String, scope: HealthScope) -> some View {
        LabeledContent(title) {
            if health.isConnected(scope) {
                Button("Trennen", role: .destructive) {
                    health.disconnect(scope)
                    revision += 1
                }
            } else {
                Text("Nicht verbunden")
                    .foregroundStyle(Color.inkTertiary)
            }
        }
        .typeRole(.body)
    }
}
