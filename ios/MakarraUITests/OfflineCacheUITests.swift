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
    }

    private func historyRow(_ app: XCUIApplication) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Bankdrücken'")).firstMatch
    }

    private func openTab(_ app: XCUIApplication, _ title: String) {
        let tab = app.tabBars.buttons[title]
        XCTAssertTrue(tab.waitForExistence(timeout: 10), "tab \(title) missing")
        tab.tap()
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
