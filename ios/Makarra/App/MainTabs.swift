import SwiftUI

/// The app's main destinations from the navigation contract: Heute, Plan, Coach and Fortschritt,
/// with the profile in the top-right corner of the main pages instead of a fifth tab.
struct MainTabs: View {
    let session: LoginState
    @State private var selection: AppTab = .heute
    @State private var progressSection: ProgressSection = .overview
    @State private var profileOpen = false
    @State private var introAfterProfile = false
    @State private var profilePath: [ProfilePage] = []
    @State private var profile: ProfileModel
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
        _profile = State(initialValue: ProfileModel(app: session))
    }

    var body: some View {
        VStack(spacing: 0) {
            OfflineBanner(session: session)
            tabs
        }
    }

    private var tabs: some View {
        TabView(selection: $selection) {
            Tab(AppTab.heute.title, systemImage: AppTab.heute.symbol, value: AppTab.heute) {
                KraftView(
                    app: session,
                    training: training,
                    profile: profile,
                    openProfile: { open(.profile) },
                    openPlan: { selection = .plan }
                )
            }
            Tab(AppTab.plan.title, systemImage: AppTab.plan.symbol, value: AppTab.plan) {
                PlanTab(
                    app: session,
                    training: training,
                    profile: profile,
                    openProfile: { open(.profile) },
                    openToday: { selection = .heute }
                )
            }
            Tab(AppTab.coach.title, systemImage: AppTab.coach.symbol, value: AppTab.coach) {
                AICoach(
                    app: session,
                    presentation: .tab,
                    profile: profile,
                    openProfile: { open(.profile) }
                )
            }
            Tab(AppTab.fortschritt.title, systemImage: AppTab.fortschritt.symbol, value: AppTab.fortschritt) {
                ProgressTab(
                    app: session,
                    section: $progressSection,
                    profile: profile,
                    openProfile: { open(.profile) }
                )
            }
        }
        .tint(Color.kraftInk)
        .tabBarMinimizeBehavior(.onScrollDown)
        .workoutAccessory(training: training, shown: selection.showsWorkoutAccessory(workoutRunning: training.draft != nil)) {
            selection = .heute
        }
        // #373: the screen stays on only while the live workout is the surface on screen, so a
        // workout left running in another tab cannot hold the phone awake.
        .modifier(KeepScreenOnDuringWorkout(workoutRunning: training.draft != nil, liveScreenVisible: selection == .heute))
        .sheet(isPresented: $profileOpen, onDismiss: {
            guard introAfterProfile else { return }
            introAfterProfile = false
            Task { await firstRun.open() }
        }) {
            ProfileView(
                app: session,
                model: profile,
                path: $profilePath,
                openIntro: {
                    introAfterProfile = true
                    profileOpen = false
                },
                openHistory: {
                    profileOpen = false
                    progressSection = .history
                    selection = .fortschritt
                }
            )
        }
        .onChange(of: profileOpen) { _, open in
            if !open { profilePath = [] }
        }
        .onChange(of: router.pending, initial: true) { _, request in
            guard let request else { return }
            open(request.destination)
            // The profile handles its own destinations; every tab destination stays queued for
            // the tab that clears it once it acted.
            if request.destination.opensProfile { router.pending = nil }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { training.becameActive() }
        }
        .task(id: session.state == .offline) { await firstRun.evaluate() }
        .task { await profile.load() }
        .fullScreenCover(isPresented: Binding(get: { firstRun.presented }, set: { if !$0 { firstRun.close() } })) {
            FirstRunView(model: firstRun, healthAvailable: firstRun.healthSync.isAvailable)
        }
    }

    /// One place that turns a destination into tab, progress page or profile.
    private func open(_ destination: AppDestination) {
        if let tab = destination.tab {
            if let section = destination.progressSection { progressSection = section }
            selection = tab
            return
        }
        switch destination {
        case .settings:
            profilePath = [.settings]
        case .profile:
            profilePath = []
        case .heute, .plan, .coach, .progress:
            break
        }
        profileOpen = true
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
