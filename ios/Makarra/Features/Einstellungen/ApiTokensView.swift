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
                    if let url = server.pageURL(.apiTokens) { openURL(url) }
                } label: {
                    Label("Coach-/MCP-Schlüssel im Browser erstellen", systemImage: "safari")
                }
                Button {
                    if let url = server.pageURL(.mcpSetup) { openURL(url) }
                } label: {
                    Label("MCP einrichten", systemImage: "book.closed")
                }
            } footer: {
                VStack(alignment: .leading, spacing: Theme.Space.row) {
                    Text("Im Dashboard unter API-Token erstellen. Neue Schlüssel beginnen mit stk_v1_. Kopiere den Schlüssel direkt: Er wird nur einmal angezeigt.")
                    Text("Nutze einen eigenen Schlüssel pro Coach-Bot oder MCP-Verbindung. App und Bot haben getrennte Zugänge. Abmelden in der App betrifft den Bot nie.")
                }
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
            if let kind = token.kind {
                switch kind {
                case .talos:
                    Text("API-Schlüssel · stk_v1_")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkSecondary)
                case .legacy:
                    Text("Älterer Token · ft_")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkSecondary)
                case .unknown:
                    EmptyView()
                }
            }
            if let expiry = token.expiresAt {
                if token.isExpired(at: Date()) {
                    Text("Abgelaufen am \(expiry.formatted(date: .numeric, time: .omitted))")
                        .typeRole(.caption)
                        .foregroundStyle(Color.danger)
                } else {
                    Text("Gültig bis \(expiry.formatted(date: .numeric, time: .omitted))")
                        .typeRole(.caption)
                        .foregroundStyle(Color.inkSecondary)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var caption: String {
        let created = String(localized: "angelegt \(token.createdAt.formatted(date: .numeric, time: .omitted))")
        guard let used = token.lastUsedAt else { return String(localized: "\(created) · nie genutzt") }
        return String(localized: "\(created) · zuletzt genutzt \(used.formatted(date: .numeric, time: .shortened))")
    }
}
