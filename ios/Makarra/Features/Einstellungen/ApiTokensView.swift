import SwiftUI

/// API tokens for the Coach-Bot, one level below Einstellungen (#136): athletes rarely need them,
/// and revoking one must not sit next to Abmelden.
struct ApiTokensView: View {
    let settings: SettingsModel
    let server: APIServer
    @Environment(\.openURL) private var openURL

    var body: some View {
        List {
            Section {
                ForEach(settings.account?.tokens ?? []) { token in
                    TokenRow(token: token)
                        .swipeActions(edge: .trailing) {
                            if !token.isRevoked {
                                Button(role: .destructive) {
                                    Task { await settings.revoke(token) }
                                } label: {
                                    Label("Token widerrufen", systemImage: "xmark.circle")
                                }
                            }
                        }
                }
                Button {
                    if let url = server.pageURL(.dashboard) { openURL(url) }
                } label: {
                    Label("Neuen Token im Browser anlegen", systemImage: "safari")
                }
            } footer: {
                Text("App und Coach-Bot bekommen getrennte Tokens. Abmelden in der App betrifft den Bot nie.")
                    .typeRole(.caption)
                    .foregroundStyle(Color.inkTertiary)
            }
            .listRowBackground(Color.surface)
        }
        .scrollContentBackground(.hidden)
        .background(Color.paper)
        .navigationTitle("API-Token")
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct TokenRow: View {
    let token: ApiTokenInfo

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.unit) {
            HStack {
                Text(token.name)
                    .typeRole(.body)
                    .strikethrough(token.isRevoked)
                    .foregroundStyle(token.isRevoked ? Color.inkTertiary : Color.ink)
                if token.isRevoked {
                    Spacer()
                    Text("widerrufen")
                        .typeRole(.footnote)
                        .foregroundStyle(Color.inkSecondary)
                }
            }
            Text(caption)
                .typeRole(.caption)
                .foregroundStyle(Color.inkTertiary)
        }
        .accessibilityElement(children: .combine)
    }

    private var caption: String {
        let created = String(localized: "angelegt \(token.createdAt.formatted(date: .numeric, time: .omitted))")
        guard let used = token.lastUsedAt else { return String(localized: "\(created) · nie genutzt") }
        return String(localized: "\(created) · zuletzt genutzt \(used.formatted(date: .numeric, time: .shortened))")
    }
}
