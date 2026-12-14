import SwiftUI
import UIKit

/// First launch: sign in with the stammkneipe account (Ory). Pasting a token or Talos API key stays as a
/// fallback, for example when the coach bot's token should run the app.
struct TokenEntryView: View {
    let session: LoginState
    @State private var pasted = ""
    @State private var failure: String?
    @State private var busy = false
    @State private var showsTokenEntry = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    VStack(alignment: .leading, spacing: Theme.Space.row) {
                        Text("Willkommen bei \(AppName.current)")
                            .typeRole(.sectionHead)
                            .foregroundStyle(Color.ink)
                        Text("Ein Konto für alle stammkneipe.dev-Apps. Danach bleibt die App angemeldet.")
                            .typeRole(.subhead)
                            .foregroundStyle(Color.inkSecondary)
                    }
                    .padding(.vertical, Theme.Space.unit)
                    VStack(alignment: .leading, spacing: Theme.Space.row) {
                        Button {
                            Task { await browserLogin() }
                        } label: {
                            if busy {
                                ProgressView()
                            } else {
                                Label("Anmelden oder registrieren", systemImage: "person.crop.circle.badge.checkmark")
                            }
                        }
                        // Icon and title centered together; a form row would give the Label an icon column.
                        .labelStyle(.titleAndIcon)
                        .buttonSizing(.flexible)
                        .buttonStyle(.glassProminent)
                        .tint(Color.kraftFill)
                        .disabled(busy)
                        Text("Mit Apple, Google oder Passkey")
                            .typeRole(.subhead)
                            .foregroundStyle(Color.inkSecondary)
                    }
                    if let failure {
                        Text(failure)
                            .typeRole(.footnote)
                            .foregroundStyle(Color.danger)
                    }
                }
                .listRowBackground(Color.surface)

                Section {
                    DisclosureGroup("Mit API-Token anmelden", isExpanded: $showsTokenEntry) {
                        TextField("ft_… oder stk_v1_…", text: $pasted, axis: .vertical)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .font(.body.monospaced())
                            .accessibilityLabel("API-Token")
                        PasteButton(payloadType: String.self) { values in
                            if let value = values.first { pasted = value }
                        }
                        .accessibilityLabel("Aus Zwischenablage einfügen")
                        Button("Mit Token anmelden") {
                            Task { await pasteLogin() }
                        }
                        .disabled(busy || pasted.isEmpty)
                    }
                    .typeRole(.body)
                } footer: {
                    Text("Für die App brauchst du keinen API-Schlüssel. Schlüssel sind für Coach-Bots und MCP-Verbindungen gedacht.")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkSecondary)
                }
                .listRowBackground(Color.surface)
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(AppName.current)
        }
    }

    private func browserLogin() async {
        busy = true
        defer { busy = false }
        let device = UIDevice.current.name
        failure = await session.signInWithBrowser(using: SystemWebAuthenticator(), deviceName: device)?.userMessage
    }

    private func pasteLogin() async {
        busy = true
        defer { busy = false }
        failure = await session.signIn(pasted: pasted)?.userMessage
        if failure == nil { pasted = "" }
    }
}
