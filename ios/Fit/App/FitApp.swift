import SwiftUI

@main
struct FitApp: App {
    var body: some Scene {
        WindowGroup {
            MainTabs()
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
