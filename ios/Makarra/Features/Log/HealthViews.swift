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
            .listRowInsets(EdgeInsets(top: 2, leading: Theme.Space.cardPad, bottom: 2, trailing: Theme.Space.cardPad))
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

/// The words under each scope row. iOS reports write access only, so every line says
/// "Schreiben"; whether reading is allowed cannot be known and is never claimed.
enum HealthWriteCopy {
    static func line(_ status: HealthWriteStatus) -> String {
        switch status {
        case .allowed: String(localized: "Schreiben: Erlaubt")
        case .denied: String(localized: "Schreiben: Nicht erlaubt")
        case .notAsked: String(localized: "Schreiben: Noch nicht gefragt")
        }
    }
}

/// Einstellungen → Apple Health: what is connected, what iOS allows, a way to ask again, a way to
/// stop, and where to change a decision the app cannot.
struct HealthSettingsSection: View {
    let health: HealthSync
    @Environment(\.scenePhase) private var scenePhase
    @State private var revision = 0
    @State private var asking = false

    var body: some View {
        Section {
            if health.isAvailable {
                Text("Makarra schreibt Krafttrainings und Wiegungen nach Apple Health und liest Radfahrten, Schwimmen und Körpergewicht.")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
                row(String(localized: "Trainings"), scope: .workouts)
                row(String(localized: "Körpergewicht"), scope: .bodyMass)
                Button {
                    asking = true
                    Task {
                        await health.requestAccessAgain()
                        asking = false
                        revision += 1
                    }
                } label: {
                    Label("Zugriff erneut anfragen", systemImage: "arrow.clockwise")
                }
                .disabled(asking)
                Text("Health-App öffnen → Teilen → Apps → Makarra")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkSecondary)
            } else {
                Text("Apple Health ist auf diesem Gerät nicht verfügbar.")
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
            }
        } header: {
            Text("Apple Health")
        } footer: {
            Text("Verbinden auf den Seiten Rad, Schwimmen und Gewicht. Welche Daten die App lesen und schreiben darf, regelst du in der Health-App.")
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .listRowBackground(Color.surface)
        .id(revision)
        // Back from the Health app: iOS has a new answer, so the rows re-read it.
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { revision += 1 }
        }
    }

    @ViewBuilder
    private func row(_ title: String, scope: HealthScope) -> some View {
        let connected = health.isConnected(scope)
        let status = HealthWriteCopy.line(health.writeStatus(scope))
        let base = LabeledContent {
            if connected {
                Button("Trennen", role: .destructive) {
                    health.disconnect(scope)
                    revision += 1
                }
            } else {
                Text("Nicht verbunden")
                    .foregroundStyle(Color.inkTertiary)
            }
        } label: {
            VStack(alignment: .leading, spacing: Theme.Space.unit) {
                Text(title)
                Text(status)
                    .typeRole(.footnote)
                    .foregroundStyle(Color.inkSecondary)
            }
        }
        .typeRole(.body)

        if connected {
            // "Trennen" stays its own button, with the row's texts beside it.
            base
        } else {
            // One VoiceOver element: title, write status and connection state once each. The
            // trailing text stays visible, but is not read a second time as its own element.
            base
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(
                    Text(verbatim: "\(title), \(status), \(String(localized: "Nicht verbunden"))")
                )
        }
    }
}
