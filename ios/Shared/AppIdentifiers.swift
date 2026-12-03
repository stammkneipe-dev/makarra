/// Every identifier under `dev.stammkneipe.makarra`, written once. Table: docs/ios/plan.md, "Kennungen".
/// project.yml repeats the bundle ids, the App Group, and the refresh task id as build settings,
/// because Info.plist and the entitlements need them; MakarraTests checks that both copies agree.
enum AppIdentifiers {
    static let app = "dev.stammkneipe.makarra"
    static let widgets = "dev.stammkneipe.makarra.widgets"
    static let watchApp = "dev.stammkneipe.makarra.watchkitapp"
    static let appGroup = "group.dev.stammkneipe.makarra"
    /// App-only keychain service, no shared access group: widgets never see the token.
    static let tokenKeychainService = "dev.stammkneipe.makarra.token"
    static let refreshTask = "dev.stammkneipe.makarra.refresh"
}
