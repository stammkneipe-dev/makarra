import XCTest

/// Captures heute, plan, coach, fortschritt, profil and heute in dark mode from the real debug
/// views. The attachments are exported from the xcresult into `$TMPDIR/opencode/nav-ios-*.png`.
@MainActor
final class NavigationScreenshotsUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testNavigationScreens() {
        let app = launch(style: "Light")
        XCTAssertTrue(app.tabBars.buttons["Heute"].waitForExistence(timeout: 10))
        shot(app, "heute")

        app.tabBars.buttons["Plan"].tap()
        XCTAssertTrue(app.staticTexts["Diese Woche"].waitForExistence(timeout: 10))
        shot(app, "plan")

        app.tabBars.buttons["Coach"].tap()
        XCTAssertTrue(app.textFields.firstMatch.waitForExistence(timeout: 10))
        shot(app, "coach")

        app.tabBars.buttons["Fortschritt"].tap()
        XCTAssertTrue(app.segmentedControls.buttons["Übersicht"].waitForExistence(timeout: 10))
        shot(app, "fortschritt")

        app.buttons["open-profile"].tap()
        XCTAssertTrue(app.navigationBars["Profil"].waitForExistence(timeout: 10))
        shot(app, "profil")
    }

    func testHeuteDark() {
        let app = launch(style: "Dark")
        XCTAssertTrue(app.tabBars.buttons["Heute"].waitForExistence(timeout: 10))
        shot(app, "heute-dunkel")
    }

    func testTodayEmpty() {
        let app = launch(style: "Light", demo: "empty")
        XCTAssertTrue(app.staticTexts["Nichts geplant"].waitForExistence(timeout: 10))
        shot(app, "heute-leer")
    }

    /// The tab bar and both tiles at an accessibility text size on the smallest supported phone.
    func testHeuteSmallLargeFont() {
        let app = launch(style: "Light", demo: "empty", size: "UICTContentSizeCategoryAccessibilityXL")
        XCTAssertTrue(app.tabBars.buttons["Heute"].waitForExistence(timeout: 10))
        let free = app.buttons["start-free"]
        for _ in 0..<8 where !free.exists { app.swipeUp() }
        XCTAssertTrue(free.waitForExistence(timeout: 10))
        shot(app, "heute-klein-grossschrift")
    }

    private func launch(style: String, demo: String = "planned", size: String? = nil) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-AppleInterfaceStyle", style]
        if let size {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", size]
        }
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
