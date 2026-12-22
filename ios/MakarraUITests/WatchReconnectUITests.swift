import XCTest

/// Render-only fixture for the late-Watch warning in the active workout (#69). It uses the Debug
/// demo stand-in, not WatchConnectivity or HealthKit; unit tests cover the real retry rules.
@MainActor
final class WatchReconnectUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testMissedWatchWarningOffersNativeRetry() {
        let app = launch()
        let warning = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Die Watch hat den Start verpasst")).firstMatch
        XCTAssertTrue(warning.waitForExistence(timeout: 10))
        let copy = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "nur die Steuerung")).firstMatch
        XCTAssertTrue(copy.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "nicht live aufgezeichnet")).firstMatch.exists)
        let retry = app.buttons["Watch erneut verbinden"].firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 5))

        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "watch-reconnect-warning"
        shot.lifetime = .keepAlways
        add(shot)

        retry.tap()
        let opened = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Watch-App geöffnet")).firstMatch
        XCTAssertTrue(opened.waitForExistence(timeout: 10))
        XCTAssertTrue(opened.label.contains("nicht live aufgezeichnet"))
        XCTAssertTrue(retry.waitForExistence(timeout: 3), "manual retry stays available because launch is not proof of controls")
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 3))
    }

    func testFailedLaunchCopyDoesNotBlameHealthPermission() {
        let app = launch(fail: true)
        let retry = app.buttons["Watch erneut verbinden"].firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 10))
        retry.tap()
        let failed = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Watch-App konnte nicht geöffnet werden")).firstMatch
        XCTAssertTrue(failed.waitForExistence(timeout: 10))
        XCTAssertTrue(failed.label.contains("nicht live aufgezeichnet"))
        XCTAssertTrue(failed.label.contains("nur für künftige Trainings"))
        XCTAssertFalse(failed.label.contains("prüfe die Health-Freigabe"))
        XCTAssertTrue(app.buttons["Watch erneut verbinden"].waitForExistence(timeout: 3))
    }

    private func launch(fail: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "live"
        app.launchEnvironment["MAKARRA_DEMO_WATCH_MISSED"] = "1"
        if fail { app.launchEnvironment["MAKARRA_DEMO_WATCH_FAIL"] = "1" }
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        return app
    }
}
