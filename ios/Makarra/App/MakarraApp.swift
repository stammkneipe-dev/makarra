import SwiftUI

@main
struct MakarraApp: App {
    @State private var session: LoginState
    /// One per process (#221): built here, not in a view's init, which SwiftUI runs again on every
    /// refresh. The watch link and the lock-screen skip reach it through `LiveTraining.model`.
    @State private var training: TrainingModel

    init() {
        let session: LoginState
        let training: TrainingModel
        #if DEBUG
        if let demo = DemoLaunch.current {
            session = demo.login()
            training = demo.training(app: session)
        } else {
            session = SessionCoordinator.shared.session
            training = TrainingModel(app: session)
        }
        #else
        session = SessionCoordinator.shared.session
        training = TrainingModel(app: session)
        #endif
        SessionCoordinator.shared.register(session)
        _session = State(initialValue: session)
        _training = State(initialValue: training)
        LiveTraining.model = training
        RestSkip.handler = { await LiveTraining.skipRest() }
        // Wires the channel before activating it, so the first watch command finds a receiver.
        #if !MAKARRA_DEVICE_TEST_HOST
        _ = PhoneWatchLink.shared
        SystemWatchChannel.shared.activate()
        #endif
        StartWorkout.handler = { IntentRouter.shared.startWorkout(signedIn: SessionCoordinator.shared.session.hasToken) }
    }

    var body: some Scene {
        WindowGroup {
            RootView(session: session, training: training)
        }
    }
}

struct RootView: View {
    let session: LoginState
    let training: TrainingModel
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Group {
            #if DEBUG
            if let scene = CoachDemoScene.current {
                AICoach(app: session, demo: scene)
            } else {
                content
            }
            #else
            content
            #endif
        }
    }

    @ViewBuilder private var content: some View {
        Group {
            if let update = session.updateRequired {
                UpdateRequiredView(update: update)
            } else {
                switch session.state {
                case .restoring: LaunchView()
                case .signedOut: TokenEntryView(session: session)
                case .signedIn, .offline: MainTabs(session: session, training: training)
                }
            }
        }
        .task { await session.restore() }
        .task(id: session.state) {
            switch session.state {
            case .signedIn:
                await ExerciseIndex.refresh(app: session)
                #if !MAKARRA_DEVICE_TEST_HOST
                await WidgetSync(app: session).refresh()
                #endif
            case .signedOut:
                training.signedOut()
                #if !MAKARRA_DEVICE_TEST_HOST
                await WidgetSync(app: session).clear()
                #endif
            case .restoring, .offline:
                break
            }
        }
        .onChange(of: scenePhase) { _, phase in
            guard phase == .active else { return }
            // An intent in another process may have removed a revoked token; never keep showing
            // a signed-in UI without credentials (finding #17).
            session.reconcileVault()
            switch session.state {
            case .signedIn:
                #if !MAKARRA_DEVICE_TEST_HOST
                Task { await WidgetSync(app: session).refresh() }
                #endif
            case .offline: Task { await session.reconnect() }
            case .restoring, .signedOut: break
            }
        }
    }
}

/// The visible app name, read from the bundle. project.yml sets it once.
enum AppName {
    static var current: String {
        let info = Bundle.main.localizedInfoDictionary ?? Bundle.main.infoDictionary ?? [:]
        return info["CFBundleDisplayName"] as? String ?? info["CFBundleName"] as? String ?? ""
    }
}
