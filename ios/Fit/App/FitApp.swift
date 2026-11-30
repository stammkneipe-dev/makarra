import SwiftUI

@main
struct FitApp: App {
    @State private var session = LoginState()

    var body: some Scene {
        WindowGroup {
            RootView(session: session)
        }
    }
}

struct RootView: View {
    let session: LoginState

    var body: some View {
        Group {
            switch session.state {
            case .signedOut: TokenEntryView(session: session)
            case .signedIn(let profile): MainTabs(session: session, profile: profile)
            }
        }
        .task { await session.restore() }
    }
}

/// The visible app name, read from the bundle. project.yml sets it once.
enum AppName {
    static var current: String {
        let info = Bundle.main.localizedInfoDictionary ?? Bundle.main.infoDictionary ?? [:]
        return info["CFBundleDisplayName"] as? String ?? info["CFBundleName"] as? String ?? ""
    }
}
