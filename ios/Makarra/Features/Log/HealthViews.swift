import SwiftUI

/// The in-context ask for Health access, shown above a list until the scope is connected.
struct HealthConnectRow: View {
    let text: String
    let connect: () async -> Void
    @State private var asking = false

    var body: some View {
        Section {
            Button {
                asking = true
                Task {
                    await connect()
                    asking = false
                }
            } label: {
                Label {
                    VStack(alignment: .leading, spacing: Theme.Space.unit) {
                        Text("Mit Apple Health verbinden")
                            .typeRole(.body)
                            .foregroundStyle(Color.ink)
                        Text(text)
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkSecondary)
                    }
                } icon: {
                    Image(systemName: "heart.fill")
                        .foregroundStyle(Color.danger)
                        .accessibilityHidden(true)
                }
            }
            .disabled(asking)
        }
        .listRowBackground(Color.surface)
    }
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
