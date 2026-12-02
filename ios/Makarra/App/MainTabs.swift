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

    /// The tab that shows the live training.
    static let training = AppTab.kraft

    /// The workout accessory shows on every tab while a workout runs, except on the one that
    /// already shows the live training with its own bar.
    func showsWorkoutAccessory(workoutRunning: Bool) -> Bool {
        workoutRunning && self != Self.training
    }
}

struct MainTabs: View {
    let session: LoginState
    @State private var selection: AppTab = .kraft
    /// Owned here, not by the Kraft tab, so the accessory on the other tabs sees the same workout.
    @State private var training: TrainingModel
    private let router = IntentRouter.shared

    init(session: LoginState) {
        self.session = session
        _training = State(initialValue: TrainingModel(app: session))
    }

    var body: some View {
        TabView(selection: $selection) {
            ForEach(AppTab.allCases) { tab in
                Tab(tab.title, systemImage: tab.symbol, value: tab) {
                    switch tab {
                    case .kraft: KraftView(app: session, training: training)
                    case .rad: RadView(app: session)
                    case .gewicht: GewichtView(app: session)
                    case .verlauf: VerlaufView(app: session)
                    case .einstellungen: SettingsView(app: session)
                    }
                }
            }
        }
        .tint(Color.kraft)
        .tabBarMinimizeBehavior(.onScrollDown)
        .workoutAccessory(training: training, shown: selection.showsWorkoutAccessory(workoutRunning: training.draft != nil)) {
            selection = AppTab.training
        }
        .onChange(of: router.pending, initial: true) { _, request in
            if request == .startWorkout { selection = AppTab.training }
        }
    }
}

private extension View {
    /// `tabViewBottomAccessory(isEnabled:)` needs iOS 26.1; on 26.0 the accessory is left out
    /// rather than shown empty.
    @ViewBuilder
    func workoutAccessory(training: TrainingModel, shown: Bool, open: @escaping () -> Void) -> some View {
        if #available(iOS 26.1, *) {
            tabViewBottomAccessory(isEnabled: shown) {
                if let draft = training.draft {
                    // Rebuilt when the draft changes; the countdown itself ticks without updates.
                    WorkoutAccessory(content: WorkoutAccessoryContent(draft: draft, now: Date()), open: open)
                }
            }
        } else {
            self
        }
    }
}
