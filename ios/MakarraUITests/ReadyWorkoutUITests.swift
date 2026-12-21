import XCTest

/// A ready workout (ADR-037) planned from "Training planen" starts like any plan. Offline through
/// `MAKARRA_DEMO=home`, which answers the plan request with a plan for today.
@MainActor
final class ReadyWorkoutUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testStartingAReadyWorkoutOpensTheLiveWorkout() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "home"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-ownedEquipment", "unset"]
        app.launch()
        openSources(app)
        let row = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Zuhause Ganzkörper 15 min")).firstMatch
        for _ in 0..<4 where !row.exists || row.frame.maxY > app.frame.maxY {
            app.swipeUp(velocity: .slow)
        }
        XCTAssertTrue(row.waitForExistence(timeout: 10), "ready workout row missing")
        XCTAssertTrue(row.isHittable)
        XCTAssertTrue(row.label.contains("15 min"), "minutes missing: \(row.label)")
        row.tap()
        let start = app.buttons["Jetzt starten"]
        XCTAssertTrue(start.waitForExistence(timeout: 10), "start alert missing")
        start.tap()
        XCTAssertTrue(app.buttons["Trainingsoptionen"].waitForExistence(timeout: 10), "live workout did not open")
    }

    func testBodyweightOnlyHidesTheBandWorkout() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "home"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-ownedEquipment", ""]
        app.launch()
        openSources(app)
        let bodyweight = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Core 10 min")).firstMatch
        for _ in 0..<4 where !bodyweight.exists { app.swipeUp() }
        XCTAssertTrue(bodyweight.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Band Oberkörper")).firstMatch.exists)
    }

    private func openSources(_ app: XCUIApplication) {
        navOpenTab(app, "Plan")
        let plan = app.buttons["Training planen"]
        for _ in 0..<4 where !plan.exists || !plan.isHittable { app.swipeUp(velocity: .slow) }
        XCTAssertTrue(plan.isHittable)
        plan.tap()
        app.buttons["Vorlagen"].tap()
    }
}
