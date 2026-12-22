import XCTest

/// The intro end to end, offline through `MAKARRA_DEMO=onboarding` (a fresh account, a Health store
/// that never prompts). These are the device-safe counterparts of the audit's FirstRun walk; the
/// coordinator runs them on the iPhone and the simulator.
@MainActor
final class IntroCoachUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func launch(
        coachOff: Bool = false
    ) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "onboarding"
        if coachOff { app.launchEnvironment["MAKARRA_DEMO_COACH_OFF"] = "1" }
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        return app
    }

    /// Walks Welcome → Health → the plan choice; the `next` helper covers the Health double-tap.
    private func reachPlanChoice(_ app: XCUIApplication) {
        let next = app.buttons["first-run-next"]
        XCTAssertTrue(app.staticTexts["Willkommen bei Makarra"].waitForExistence(timeout: 10))
        next.tap()
        XCTAssertTrue(app.staticTexts["Apple Health"].waitForExistence(timeout: 5))
        next.tap()
        XCTAssertTrue(next.waitForExistence(timeout: 5))
        next.tap()
        XCTAssertTrue(app.staticTexts["Wie willst du planen?"].waitForExistence(timeout: 5))
    }

    /// (a) Coach path: the choice offers the coach, its consent screen, and a way back to self-planning.
    func testCoachChoiceOpensConsentAndFallsBackToSelf() {
        let app = launch()
        reachPlanChoice(app)
        XCTAssertTrue(app.buttons["Mit KI-Coach planen"].waitForExistence(timeout: 5))
        app.buttons["Mit KI-Coach planen"].tap()
        XCTAssertTrue(app.buttons["Einwilligen und fortfahren"].waitForExistence(timeout: 5))
        app.buttons["Schließen"].tap()
        XCTAssertTrue(app.buttons["Selbst planen"].waitForExistence(timeout: 5))
        app.buttons["Selbst planen"].tap()
        XCTAssertTrue(app.staticTexts["Wie oft pro Woche?"].waitForExistence(timeout: 5))
    }

    /// (b) Coach unavailable: the choice says so and offers only "Selbst planen".
    func testCoachUnavailableFallsBackToSelf() {
        let app = launch(coachOff: true)
        reachPlanChoice(app)
        XCTAssertFalse(app.buttons["Mit KI-Coach planen"].exists)
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'nicht erreichbar'")).firstMatch.exists)
        app.buttons["Selbst planen"].tap()
        XCTAssertTrue(app.staticTexts["Wie oft pro Woche?"].waitForExistence(timeout: 5))
    }

    /// (c) Self path: frequency → experience/equipment → the suggested plan → start.
    func testSelfPathReachesTheSuggestedPlan() {
        let app = launch()
        reachPlanChoice(app)
        app.buttons["Selbst planen"].tap()
        XCTAssertTrue(app.staticTexts["Wie oft pro Woche?"].waitForExistence(timeout: 5))
        app.buttons["first-run-next"].tap()
        XCTAssertTrue(app.staticTexts["Erfahrung und Geräte"].waitForExistence(timeout: 5))
        app.buttons["first-run-next"].tap()
        XCTAssertTrue(app.staticTexts["Dein Plan"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Ganzkörper Einsteiger'")).firstMatch.waitForExistence(timeout: 5))
        app.buttons["Plan ansehen"].tap()
        XCTAssertTrue(app.tabBars.firstMatch.waitForExistence(timeout: 10), "the intro did not close")
    }

    /// (d) Skip closes the intro; "Einführung erneut ansehen" in Einstellungen reopens it.
    func testSkipThenReplayFromSettings() {
        let app = launch()
        let skip = app.buttons["Überspringen"]
        XCTAssertTrue(skip.waitForExistence(timeout: 10))
        skip.tap()
        XCTAssertTrue(app.tabBars.firstMatch.waitForExistence(timeout: 10))

        let profile = app.buttons["open-profile"]
        XCTAssertTrue(profile.waitForExistence(timeout: 10))
        profile.tap()
        let settings = app.buttons["profile.settings"]
        for _ in 0..<6 where !settings.exists || !settings.isHittable { app.swipeUp(velocity: .slow) }
        XCTAssertTrue(settings.isHittable)
        settings.tap()
        let entry = app.buttons["Einführung ansehen"]
        for _ in 0..<10 where !entry.isHittable { app.swipeUp() }
        entry.tap()
        XCTAssertTrue(app.staticTexts["Willkommen bei Makarra"].waitForExistence(timeout: 10))
    }
}
