import SwiftUI

/// The four tabs from docs/ios/plan.md, section 3. Selection is not persisted; trackers inside
/// the Tracking tab are, see `Tracker`.
enum AppTab: String, CaseIterable, Identifiable, Sendable {
    case kraft
    case tracking
    case verlauf
    case einstellungen

    var id: Self { self }

    var title: String {
        switch self {
        case .kraft: String(localized: "Kraft")
        case .tracking: String(localized: "Tracking")
        case .verlauf: String(localized: "Verlauf")
        case .einstellungen: String(localized: "Einstellungen")
        }
    }

    /// The tab bar fills the symbol itself when the tab is selected.
    var symbol: String {
        switch self {
        case .kraft: "dumbbell"
        case .tracking: "chart.line.uptrend.xyaxis"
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
    /// The app's one model (`MakarraApp`), so the accessory on the other tabs sees the same workout.
    let training: TrainingModel
    @State private var firstRun: FirstRunModel
    private let router = IntentRouter.shared
    @Environment(\.scenePhase) private var scenePhase

    init(session: LoginState, training: TrainingModel) {
        self.session = session
        self.training = training
        #if DEBUG
        let firstRun = DemoLaunch.current?.firstRun(app: session) ?? FirstRunModel(app: session, healthSync: HealthSync(app: session))
        #else
        let firstRun = FirstRunModel(app: session, healthSync: HealthSync(app: session))
        #endif
        _firstRun = State(initialValue: firstRun)
    }

    var body: some View {
        TabView(selection: $selection) {
            ForEach(AppTab.allCases) { tab in
                Tab(tab.title, systemImage: tab.symbol, value: tab) {
                    switch tab {
                    case .kraft: KraftView(app: session, training: training)
                    case .tracking: TrackingView(app: session)
                    case .verlauf: VerlaufView(app: session)
                    case .einstellungen: SettingsView(app: session) { Task { await firstRun.open() } }
                    }
                }
            }
        }
        .tint(Color.kraftInk)
        .tabBarMinimizeBehavior(.onScrollDown)
        .safeAreaInset(edge: .top, spacing: 0) {
            OfflineBanner(session: session)
        }
        .workoutAccessory(training: training, shown: selection.showsWorkoutAccessory(workoutRunning: training.draft != nil)) {
            selection = AppTab.training
        }
        // #373: the screen stays on only while the live workout is the surface on screen, so a
        // workout left running in another tab cannot hold the phone awake.
        .modifier(KeepScreenOnDuringWorkout(workoutRunning: training.draft != nil, liveScreenVisible: selection == AppTab.training))
        .onChange(of: router.pending, initial: true) { _, request in
            if let request { selection = request.tab }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { training.becameActive() }
        }
        .task(id: session.state == .offline) { await firstRun.evaluate() }
        .fullScreenCover(isPresented: Binding(get: { firstRun.presented }, set: { if !$0 { firstRun.close() } })) {
            FirstRunView(model: firstRun, healthAvailable: firstRun.healthSync.isAvailable)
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
