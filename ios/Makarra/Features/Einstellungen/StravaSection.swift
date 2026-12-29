import SwiftUI

/// The Strava connection in the profile: connect in the browser sheet, disconnect here.
/// Hidden while the deployment has no Strava client.
struct StravaSection: View {
    let app: LoginState
    let connection: StravaConnection?
    let reload: () async -> Void
    @State private var busy = false
    @State private var error: APIError?
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Group {
            if connection?.enabled == true {
                Section {
                    if connection?.connected == true {
                        Label("Verbunden", systemImage: "checkmark.circle")
                        Button("Verbindung trennen", role: .destructive) {
                            Task { await disconnect() }
                        }
                        .disabled(busy)
                        .accessibilityIdentifier("strava.disconnect")
                    } else {
                        Button {
                            Task { await connect() }
                        } label: {
                            Label("Mit Strava verbinden", systemImage: "link")
                        }
                        .disabled(busy)
                        .accessibilityIdentifier("strava.connect")
                    }
                    if let error {
                        Text(error.userMessage)
                            .typeRole(.caption)
                            .foregroundStyle(Color.red)
                    }
                } header: {
                    Text("Strava")
                } footer: {
                    Text("Es öffnet sich der Browser. Melde dich dort bei Strava an und erlaube das Veröffentlichen. Makarra liest keine Strava-Daten.")
                        .typeRole(.caption)
                }
                .listRowBackground(Color.surface)
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { Task { await reload() } }
        }
    }

    private func connect() async {
        guard let page = app.server.pageURL(.stravaConnect) else { return }
        let url = page.appending(queryItems: [URLQueryItem(name: "client", value: "ios")])
        busy = true
        defer { busy = false }
        do {
            _ = try await SystemWebAuthenticator()
                .authenticate(url: url, callbackScheme: AppLogin.callbackScheme)
        } catch {
            // Cancelled sheet or no callback: the reload below shows the real state either way.
        }
        await reload()
    }

    private func disconnect() async {
        busy = true
        defer { busy = false }
        do {
            _ = try await app.send(Endpoint<StravaDisconnected>.stravaDisconnect)
            await reload()
        } catch {
            self.error = error
        }
    }
}
