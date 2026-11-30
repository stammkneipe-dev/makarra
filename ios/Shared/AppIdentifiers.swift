/// Every identifier under `dev.stammkneipe.fit`, written once. Table: docs/ios/plan.md, "Kennungen".
/// project.yml repeats the bundle ids, the App Group, and the refresh task id as build settings,
/// because Info.plist and the entitlements need them; FitTests checks that both copies agree.
enum AppIdentifiers {
    static let app = "dev.stammkneipe.fit"
    static let widgets = "dev.stammkneipe.fit.widgets"
    static let appGroup = "group.dev.stammkneipe.fit"
    /// App-only keychain service, no shared access group: widgets never see the token.
    static let tokenKeychainService = "dev.stammkneipe.fit.token"
    static let refreshTask = "dev.stammkneipe.fit.refresh"
}
