import XCTest

/// The Einführung end to end, offline through `MAKARRA_DEMO=onboarding` (a fresh account, a Health
/// store that never prompts). `MAKARRA_SHOTS` names a folder for one PNG per step.
@MainActor
final class FirstRunUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testWalksEveryStepAndOpensTheSuggestedPlan() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "onboarding"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()

        let next = app.buttons["first-run-next"]
        let skip = app.buttons["Überspringen"]
        XCTAssertTrue(app.staticTexts["Willkommen bei Makarra"].waitForExistence(timeout: 10))
        XCTAssertTrue(skip.exists)
        shot(app, "1-welcome")
        next.tap()

        XCTAssertTrue(app.staticTexts["Apple Health"].waitForExistence(timeout: 5))
        XCTAssertFalse(skip.exists, "Health step must not offer a skip")
        XCTAssertFalse(app.buttons["Zurück"].exists, "Health step must not offer a back")
        XCTAssertEqual(app.buttons.matching(identifier: "first-run-next").count, 1)
        shot(app, "2-health")
        next.tap()
        XCTAssertTrue(next.waitForExistence(timeout: 5))
        XCTAssertFalse(skip.exists)
        next.tap()

        XCTAssertTrue(app.staticTexts["Wie willst du planen?"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Mit KI-Coach planen"].waitForExistence(timeout: 5))
        shot(app, "3-coach-choice")
        app.buttons["Mit KI-Coach planen"].tap()
        XCTAssertTrue(app.buttons["Einwilligen und fortfahren"].waitForExistence(timeout: 5))
        app.buttons["Schließen"].tap()
        XCTAssertTrue(app.buttons["Selbst planen"].waitForExistence(timeout: 5))
        app.buttons["Selbst planen"].tap()

        XCTAssertTrue(app.staticTexts["Wie oft pro Woche?"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["2×"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label == '2×' AND selected == true")).firstMatch.exists, "2× is preselected")
        shot(app, "4-frequency")
        next.tap()

        XCTAssertTrue(app.staticTexts["Erfahrung und Geräte"].waitForExistence(timeout: 5))
        shot(app, "5-profile")
        next.tap()

        XCTAssertTrue(app.staticTexts["Dein Plan"].waitForExistence(timeout: 5))
        // From the demo fixture via the server list, not app copy.
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Ganzkörper Einsteiger'")).firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Zwei Ganzkörper-Einheiten'")).firstMatch.exists)
        shot(app, "6-plan")
        app.buttons["Plan ansehen"].tap()
        // TODO(#510): the intent-router race drops this once KraftView stops consuming `.showProgram`.
        XCTAssertTrue(app.navigationBars["Ganzkörper Einsteiger"].waitForExistence(timeout: 10), "plan detail did not open")
    }

    /// A Health request that never answers still offers a way on (lost HealthKit callback).
    func testHealthWaitCanBeSkipped() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "onboarding"
        app.launchEnvironment["MAKARRA_DEMO_HEALTH_HANG"] = "1"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        let next = app.buttons["first-run-next"]
        XCTAssertTrue(app.staticTexts["Willkommen bei Makarra"].waitForExistence(timeout: 10))
        next.tap()
        XCTAssertTrue(app.staticTexts["Apple Health"].waitForExistence(timeout: 5))
        next.tap()
        let skip = app.buttons["first-run-health-skip"]
        XCTAssertTrue(skip.waitForExistence(timeout: 5), "waiting Health step must offer a skip")
        shot(app, "2b-health-waiting")
        skip.tap()
        XCTAssertTrue(app.staticTexts["Wie willst du planen?"].waitForExistence(timeout: 5))
    }

    func testReopensFromSettings() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "onboarding"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        let skip = app.buttons["Überspringen"]
        XCTAssertTrue(skip.waitForExistence(timeout: 10))
        skip.tap()
        navOpenSettings(app)
        let entry = app.buttons["Einführung ansehen"]
        for _ in 0..<10 where !entry.isHittable { app.swipeUp() }
        entry.tap()
        XCTAssertTrue(app.staticTexts["Willkommen bei Makarra"].waitForExistence(timeout: 10))
    }

    private func shot(_ app: XCUIApplication, _ name: String) {
        let image = XCTAttachment(screenshot: app.screenshot())
        image.name = name
        image.lifetime = .keepAlways
        add(image)
        guard let folder = ProcessInfo.processInfo.environment["MAKARRA_SHOTS"] else { return }
        let url = URL(fileURLWithPath: folder).appending(path: "\(name).png")
        try? app.screenshot().pngRepresentation.write(to: url)
    }
}