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
    @State private var selection: AppTab = .kraft
    private let router = IntentRouter.shared

    var body: some View {
        TabView(selection: $selection) {
            ForEach(AppTab.allCases) { tab in
                Tab(tab.title, systemImage: tab.symbol, value: tab) {
                    if tab == .einstellungen {
                        SettingsView(app: session)
                    } else if tab == .kraft {
                        KraftView(app: session)
                    } else if tab == .rad {
                        RadView(app: session)
                    } else if tab == .gewicht {
                        GewichtView(app: session)
                    } else if tab == .verlauf {
                        VerlaufView(app: session)
                    } else {
                        EmptyTab(tab: tab)
                    }
                }
            }
        }
        .tint(Color.kraft)
        .onChange(of: router.pending, initial: true) { _, request in
            if request == .startWorkout { selection = .kraft }
        }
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
