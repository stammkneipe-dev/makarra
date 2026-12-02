import SwiftUI

/// The five tabs from docs/ios/plan.md, section 3.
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
}

struct MainTabs: View {
    let session: LoginState
    @State private var selection: AppTab = .kraft
    private let router = IntentRouter.shared

    var body: some View {
        TabView(selection: $selection) {
            ForEach(AppTab.allCases) { tab in
                Tab(tab.title, systemImage: tab.symbol, value: tab) {
                    switch tab {
                    case .kraft: KraftView(app: session)
                    case .rad: RadView(app: session)
                    case .gewicht: GewichtView(app: session)
                    case .verlauf: VerlaufView(app: session)
                    case .einstellungen: SettingsView(app: session)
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
