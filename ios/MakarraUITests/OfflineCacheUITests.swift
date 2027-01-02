import XCTest

/// Issue #203: a launch without the network shows what the last online launch loaded, with the
/// offline banner, instead of empty screens. The first launch fills the demo cache, the second
/// reads it with every request failing.
@MainActor
final class OfflineCacheUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testCachedHistoryShowsWithTheOfflineBanner() {
        let cache = UUID().uuidString

        let online = launch(demo: "empty", cache: cache)
        openTab(online, "Verlauf")
        XCTAssertTrue(historyRow(online).waitForExistence(timeout: 15), "online history missing")
        online.terminate()

        let offline = launch(demo: "offline", cache: cache)
        XCTAssertTrue(offline.staticTexts["offline-banner"].waitForExistence(timeout: 15), "offline banner missing")
        openTab(offline, "Verlauf")
        XCTAssertTrue(historyRow(offline).waitForExistence(timeout: 10), "cached history missing")
        historyRow(offline).tap()
        let edit = offline.buttons["Bearbeiten"].firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 5))
        XCTAssertLessThanOrEqual(offline.staticTexts["offline-banner"].frame.maxY, edit.frame.minY)
        edit.tap()
        XCTAssertTrue(offline.buttons["Fertig"].firstMatch.waitForExistence(timeout: 5))
    }

    func testOfflineSettingsStillOffersSignOutAndHealth() {
        let cache = UUID().uuidString

        let online = launch(demo: "empty", cache: cache)
        openTab(online, "Einstellungen")
        let onlineSignOut = online.buttons["Abmelden"]
        XCTAssertTrue(onlineSignOut.waitForExistence(timeout: 15) || {
            for _ in 0..<10 where !onlineSignOut.exists { online.swipeUp() }
            return onlineSignOut.exists
        }(), "online sign out missing")
        online.terminate()

        let offline = launch(demo: "offline", cache: cache)
        XCTAssertTrue(offline.staticTexts["offline-banner"].waitForExistence(timeout: 15), "offline banner missing")
        openTab(offline, "Einstellungen")
        let signOut = offline.buttons["Abmelden"]
        for _ in 0..<6 where !signOut.exists { offline.swipeUp() }
        XCTAssertTrue(signOut.exists, "offline sign out hidden")
        let health = offline.staticTexts["Apple Health"]
        for _ in 0..<4 where !health.exists { offline.swipeDown() }
        XCTAssertTrue(health.exists, "offline Health controls hidden")
    }

    private func historyRow(_ app: XCUIApplication) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Bankdrücken'")).firstMatch
    }

    private func openTab(_ app: XCUIApplication, _ title: String) {
        navOpen(app, title)
    }

    private func launch(demo: String, cache: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo
        app.launchEnvironment["MAKARRA_DEMO_CACHE"] = cache
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        return app
    }
}
