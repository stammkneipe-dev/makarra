import SwiftUI

/// The five tabs from docs/ios/plan.md, section 3. Each shows its empty state until later issues fill it.
enum AppTab: String, CaseIterable, Identifiable, Sendable {
    case kraft
    case rad
    case gewicht
    case verlauf
    case einstellungen

    var id: Self { self }

    var title: String {
        switch self {
        case .kraft: "Kraft"
        case .rad: "Rad"
        case .gewicht: "Gewicht"
        case .verlauf: "Verlauf"
        case .einstellungen: "Einstellungen"
        }
    }

    /// The tab bar fills the symbol itself when the tab is selected.
    var symbol: String {
        switch self {
        case .kraft: "dumbbell"
        case .rad: "bicycle"
        case .gewicht: "scalemass"
        case .verlauf: "list.bullet.rectangle"
        case .einstellungen: "gearshape"
        }
    }

    var emptyMessage: String {
        switch self {
        default: "Noch nichts geloggt"
        }
    }
}

struct MainTabs: View {
    let session: LoginState
    let profile: Profile
    @State private var selection: AppTab = .kraft

    var body: some View {
        TabView(selection: $selection) {
            ForEach(AppTab.allCases) { tab in
                Tab(tab.title, systemImage: tab.symbol, value: tab) {
                    if tab == .einstellungen {
                        SignedInSettings(session: session, profile: profile)
                    } else {
                        EmptyTab(tab: tab)
                    }
                }
            }
        }
        .tint(Color.kraft)
    }
}

private struct EmptyTab: View {
    let tab: AppTab

    var body: some View {
        NavigationStack {
            VStack(spacing: Theme.Space.row) {
                Image(systemName: tab.symbol)
                    .typeRole(.display)
                    .foregroundStyle(Color.inkTertiary)
                    .accessibilityHidden(true)
                Text(tab.emptyMessage)
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
            }
            .padding(Theme.Space.edge)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Color.paper)
            .navigationTitle(tab.title)
            .toolbar {
                if tab == .einstellungen {
                    ToolbarItem(placement: .status) {
                        Text(AppName.current)
                            .typeRole(.caption)
                            .foregroundStyle(Color.inkTertiary)
                    }
                }
            }
        }
    }
}

/// Shows who is signed in and offers Abmelden. The full Einstellungen tab is issue #10.
private struct SignedInSettings: View {
    let session: LoginState
    let profile: Profile

    var body: some View {
        NavigationStack {
            Form {
                Section("Angemeldet als") {
                    Text(profile.displayName).typeRole(.body)
                }
                Section {
                    Button("Abmelden", role: .destructive) { session.signOut() }
                }
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .navigationTitle(AppTab.einstellungen.title)
        }
    }
}
