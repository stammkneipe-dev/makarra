import XCTest

/// Captures the Strava connection in the profile and the export sheet from the real debug
/// views. The attachments are exported from the xcresult into `$TMPDIR/opencode/strava-ui-*.png`.
@MainActor
final class StravaScreenshotsUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testStravaProfileAndExportSheet() {
        let app = launch()
        app.buttons["open-profile"].tap()
        XCTAssertTrue(app.navigationBars["Profil"].waitForExistence(timeout: 10))
        let disconnect = app.buttons["strava.disconnect"]
        for _ in 0..<6 where !disconnect.exists { app.swipeUp() }
        XCTAssertTrue(disconnect.waitForExistence(timeout: 10), "Strava section missing\n" + app.debugDescription)
        shot(app, "profile")

        let all = app.buttons["Alle Trainings"]
        for _ in 0..<4 where !all.isHittable { app.swipeUp() }
        all.tap()
        let row = app.buttons["history.workout"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10), "history row missing")
        row.tap()
        let more = app.buttons["workout.more"]
        XCTAssertTrue(more.waitForExistence(timeout: 10), "more menu missing")
        more.tap()
        app.buttons["Zu Strava exportieren"].tap()
        let preview = app.buttons["strava.export.preview"]
        XCTAssertTrue(preview.waitForExistence(timeout: 10), "export sheet missing")
        shot(app, "export-form")
        preview.tap()
        let send = app.buttons["strava.export.send"]
        for _ in 0..<4 where !send.exists { app.swipeUp() }
        XCTAssertTrue(send.waitForExistence(timeout: 10), "preview not ready")
        shot(app, "export-preview")
    }

    private func launch() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "planned"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-AppleInterfaceStyle", "Light"]
        app.launch()
        return app
    }

    private func shot(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
