import XCTest

/// Captures the empty Plan day on a narrow phone: the one Training planen call to action, in
/// dark, light and at an accessibility text size. Attachments are exported from the xcresult.
@MainActor
final class PlanEmptyScreenshotsUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testEmptyDay() {
        let app = launch()
        openPlan(app)
        shot(app, "light")
    }

    func testEmptyDayDark() {
        let app = launch()
        openPlan(app)
        shot(app, "dark")
    }

    func testEmptyDayLargeText() {
        let app = launch(size: "UICTContentSizeCategoryAccessibilityXL")
        openPlan(app)
        // The empty day and its one CTA are the subject, not the head above them.
        let empty = app.staticTexts["Nichts geplant"]
        for _ in 0..<8 where !empty.isHittable { app.swipeUp() }
        XCTAssertTrue(empty.waitForExistence(timeout: 10))
        shot(app, "large")
    }

    /// Tapping another day chip selects it and still shows the empty state.
    func testSelectingADayKeepsTheEmptyState() {
        let app = launch()
        openPlan(app)
        // Monday may be "Heute" or "Gestern"; the next week is empty on every launch day.
        app.buttons["Nächste Woche"].tap()
        let nextDay = app.buttons.matching(NSPredicate(format: "label ENDSWITH '0 Einheiten'")).element(boundBy: 1)
        XCTAssertTrue(nextDay.waitForExistence(timeout: 10))
        nextDay.tap()
        XCTAssertTrue(nextDay.isSelected)
        let empty = app.staticTexts["Nichts geplant"]
        for _ in 0..<4 where !empty.exists { app.swipeUp(velocity: .slow) }
        XCTAssertTrue(empty.waitForExistence(timeout: 10))
    }

    private func launch(size: String? = nil) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        if let size {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", size]
        }
        app.launch()
        return app
    }

    private func openPlan(_ app: XCUIApplication) {
        XCTAssertTrue(app.tabBars.buttons["Plan"].waitForExistence(timeout: 15))
        app.tabBars.buttons["Plan"].tap()
        XCTAssertTrue(app.staticTexts["Diese Woche"].waitForExistence(timeout: 15))
    }

    private func shot(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
