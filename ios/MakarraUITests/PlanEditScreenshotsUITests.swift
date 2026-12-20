import XCTest

/// Captures the plan-editing scenes from the real debug views with `MAKARRA_DEMO=plan-edits`:
/// the Plan tab with the active Trainingsplan, the move sheet, the pre-start editor, the series
/// preview with its week scope, a conflict, and dark mode. The attachments are exported from the
/// xcresult into `$TMPDIR/opencode/plan-ios-*.png`.
@MainActor
final class PlanEditScreenshotsUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testPlanTab() {
        let app = launch()
        openPlan(app)
        shot(app, "plan")
    }

    func testMoveSheet() {
        let app = launch()
        openPlan(app)
        nextWeek(app)
        XCTAssertTrue(app.staticTexts["Einheit 9 von 24"].waitForExistence(timeout: 10))
        let move = app.buttons["Verschieben"].firstMatch
        XCTAssertTrue(move.waitForExistence(timeout: 10))
        move.tap()
        XCTAssertTrue(app.navigationBars["Verschieben"].waitForExistence(timeout: 10))
        let tuesday = app.buttons["move-day-2"]
        XCTAssertTrue(tuesday.waitForExistence(timeout: 5))
        tuesday.tap()
        shot(app, "verschieben")
    }

    func testPlanEditor() {
        let app = launch()
        openPlan(app)
        nextWeek(app)
        XCTAssertTrue(app.staticTexts["Einheit 9 von 24"].waitForExistence(timeout: 10))
        let edit = app.buttons["Bearbeiten"].firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 10))
        edit.tap()
        XCTAssertTrue(app.navigationBars["Einheit bearbeiten"].waitForExistence(timeout: 10))
        shot(app, "editor")
    }

    /// A permanent 3→3 change: one Trainingsplan day moves, no weekly skip is offered.
    func testPermanentPreview() {
        let app = launch()
        openPlan(app)
        openTrainingDays(app)
        XCTAssertTrue(app.staticTexts["Vorschau"].waitForExistence(timeout: 10))
        app.buttons["weekday-2"].tap()
        app.buttons["weekday-1"].tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Erster Wechsel")).firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.switches["skip-p-run-c"].exists)
        shot(app, "vorschau")
    }

    /// One week, three days become two: Mi is left out, so the preview shows the explicit skip.
    func testWeekScope() {
        let app = launch()
        openPlan(app)
        openTrainingDays(app)
        XCTAssertTrue(app.staticTexts["Vorschau"].waitForExistence(timeout: 10))
        let week = app.segmentedControls.buttons["Nur diese Woche"].exists
            ? app.segmentedControls.buttons["Nur diese Woche"]
            : app.buttons["Nur diese Woche"]
        XCTAssertTrue(week.waitForExistence(timeout: 5))
        week.tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Nur diese Woche ab")).firstMatch.waitForExistence(timeout: 10))
        app.buttons["weekday-3"].tap()
        let skip = app.switches["skip-p-past-wed"]
        XCTAssertTrue(skip.waitForExistence(timeout: 10))
        for _ in 0..<3 where !skip.isHittable { app.swipeUp() }
        skip.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)).tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Ausgelassen")).firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Neu:")).firstMatch.exists)
        // The preview with the skip is below the toggles.
        app.swipeUp()
        shot(app, "wochenaenderung")
    }

    func testAdjustMenu() {
        let app = launch()
        openPlan(app)
        let adjust = app.buttons["Anpassen"]
        XCTAssertTrue(adjust.waitForExistence(timeout: 10))
        adjust.tap()
        XCTAssertTrue(app.buttons["Trainingstage"].waitForExistence(timeout: 10))
        shot(app, "anpassen")
    }

    func testConflict() {
        let app = launch(demo: "plan-edits-conflict")
        openPlan(app)
        openTrainingDays(app)
        // Mo becomes Di, where the routine already has a unit.
        app.buttons["weekday-2"].tap()
        app.buttons["weekday-1"].tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Belegt")).firstMatch.waitForExistence(timeout: 10))
        shot(app, "konflikt")
    }

    func testPlanDark() {
        let app = launch(style: "Dark")
        openPlan(app)
        shot(app, "plan-dunkel")
    }

    func testMaximumTextSize() {
        let app = launch(size: "UICTContentSizeCategoryAccessibilityXL")
        openPlan(app)
        shot(app, "plan-grossschrift")
    }

    private func launch(demo: String = "plan-edits", style: String = "Light", size: String? = nil) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo
        // A fixed Monday keeps the week scope and its screenshots the same on every run.
        app.launchEnvironment["MAKARRA_DEMO_TODAY"] = "2026-12-14"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-AppleInterfaceStyle", style]
        if let size {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", size]
        }
        app.launch()
        return app
    }

    private func openPlan(_ app: XCUIApplication) {
        XCTAssertTrue(app.tabBars.buttons["Plan"].waitForExistence(timeout: 15))
        app.tabBars.buttons["Plan"].tap()
        XCTAssertTrue(app.staticTexts["Mein Trainingsplan"].waitForExistence(timeout: 15))
    }

    private func nextWeek(_ app: XCUIApplication) {
        let next = app.buttons["Nächste Woche"]
        XCTAssertTrue(next.waitForExistence(timeout: 10))
        next.tap()
    }

    private func openTrainingDays(_ app: XCUIApplication) {
        let adjust = app.buttons["Anpassen"]
        XCTAssertTrue(adjust.waitForExistence(timeout: 10))
        adjust.tap()
        let days = app.buttons["Trainingstage"]
        XCTAssertTrue(days.waitForExistence(timeout: 10))
        days.tap()
        XCTAssertTrue(app.navigationBars["Trainingstage"].waitForExistence(timeout: 10))
    }

    private func shot(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
