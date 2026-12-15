import SwiftUI

@main
struct MakarraApp: App {
    @State private var session: LoginState
    /// One per process (#221): built here, not in a view's init, which SwiftUI runs again on every
    /// refresh. The watch link and the lock-screen skip reach it through `LiveTraining.model`.
    @State private var training: TrainingModel

    init() {
        #if DEBUG
        let demo = DemoLaunch.current
        let session = demo?.login() ?? LoginState(cache: OfflineCache())
        let training = demo?.training(app: session) ?? TrainingModel(app: session)
        #else
        let session = LoginState(cache: OfflineCache())
        let training = TrainingModel(app: session)
        #endif
        _session = State(initialValue: session)
        _training = State(initialValue: training)
        LiveTraining.model = training
        RestSkip.handler = { await LiveTraining.skipRest() }
        // Wires the channel before activating it, so the first watch command finds a receiver.
        _ = PhoneWatchLink.shared
        SystemWatchChannel.shared.activate()
        StartWorkout.handler = { IntentRouter.shared.startWorkout(signedIn: LoginState().hasToken) }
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
                await WidgetSync(app: session).refresh()
            case .signedOut:
                training.signedOut()
                await WidgetSync(app: session).clear()
            case .restoring, .offline:
                break
            }
        }
        .onChange(of: scenePhase) { _, phase in
            guard phase == .active else { return }
            switch session.state {
            case .signedIn: Task { await WidgetSync(app: session).refresh() }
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
