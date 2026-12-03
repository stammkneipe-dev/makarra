import SwiftUI

@main
struct MakarraApp: App {
    @State private var session = LoginState()

    init() {
        RestSkip.handler = { await LiveTraining.skipRest() }
        // Wires the channel before activating it, so the first watch command finds a receiver.
        _ = PhoneWatchLink.shared
        SystemWatchChannel.shared.activate()
        StartWorkout.handler = { IntentRouter.shared.startWorkout(signedIn: LoginState().hasToken) }
    }

    var body: some Scene {
        WindowGroup {
            RootView(session: session)
        }
    }
}

struct RootView: View {
    let session: LoginState
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Group {
            switch session.state {
            case .signedOut: TokenEntryView(session: session)
            case .signedIn: MainTabs(session: session)
            }
        }
        .task { await session.restore() }
        .task(id: session.state) {
            if case .signedIn = session.state {
                await ExerciseIndex.refresh(app: session)
                await WidgetSync(app: session).refresh()
            } else {
                await WidgetSync(app: session).clear()
            }
        }
        .onChange(of: scenePhase) { _, phase in
            guard phase == .active, case .signedIn = session.state else { return }
            Task { await WidgetSync(app: session).refresh() }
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
