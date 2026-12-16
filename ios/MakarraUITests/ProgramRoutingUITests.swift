import XCTest

/// Choosing one Trainingsplan must open that plan's detail, not its neighbour's, and the two
/// entries of the welcome card must open different pages. Offline through
/// `MAKARRA_DEMO=programs`, which serves two plans with different titles.
@MainActor
final class ProgramRoutingUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testTodayCanStartWithoutScrollingPastStats() {
        let app = launch(demo: "planned")
        let start = app.buttons["Training starten"]
        XCTAssertTrue(start.waitForExistence(timeout: 10))
        XCTAssertTrue(start.isHittable)
        start.tap()
        XCTAssertTrue(app.buttons["Trainingsoptionen"].waitForExistence(timeout: 5))
    }

    func testEachPlanRowOpensItsOwnDetail() {
        let app = launch()
        openList(app)
        open(app, plan: "Ganzkörper", workout: "Ganzkörper A")
        app.navigationBars["Ganzkörper"].buttons.firstMatch.tap()
        open(app, plan: "Oberkörper", workout: "Oberkörper B")
    }

    func testWelcomeChoicesOpenTheirOwnPage() {
        let app = launch()
        let questions = app.buttons["Drei Fragen"]
        for _ in 0..<6 where !questions.exists {
            app.swipeUp()
        }
        XCTAssertTrue(questions.waitForExistence(timeout: 10), "Drei Fragen missing")
        questions.tap()
        XCTAssertTrue(app.navigationBars["Trainingsplan finden"].waitForExistence(timeout: 10), "Drei Fragen opened another page")
        app.navigationBars["Trainingsplan finden"].buttons.firstMatch.tap()

        let allPlans = app.buttons["Alle Pläne"]
        for _ in 0..<6 where !allPlans.exists {
            app.swipeUp()
        }
        XCTAssertTrue(allPlans.waitForExistence(timeout: 10), "Alle Pläne missing")
        allPlans.tap()
        XCTAssertTrue(app.navigationBars["Trainingspläne"].waitForExistence(timeout: 10), "Alle Pläne opened another page")
    }

    private func launch(demo: String = "programs") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        return app
    }

    private func openList(_ app: XCUIApplication) {
        let allPlans = app.buttons["Alle Pläne"]
        for _ in 0..<6 where !allPlans.exists {
            app.swipeUp()
        }
        XCTAssertTrue(allPlans.waitForExistence(timeout: 10), "Alle Pläne entry missing")
        allPlans.tap()
        XCTAssertTrue(app.navigationBars["Trainingspläne"].waitForExistence(timeout: 10), "program list did not open")
    }

    /// Taps the row whose label mentions `plan` and checks the detail shows that plan.
    private func open(_ app: XCUIApplication, plan: String, workout: String) {
        let row = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", plan)).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10), "row \(plan) missing")
        row.tap()
        XCTAssertTrue(app.navigationBars[plan].waitForExistence(timeout: 10), "detail for \(plan) did not open")
        XCTAssertTrue(app.staticTexts[workout].waitForExistence(timeout: 5), "detail shows another plan than \(plan)")
        XCTAssertTrue(app.buttons["Plan starten"].exists, "detail has no start button")
    }
}
