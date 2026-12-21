import XCTest

/// Choosing one Trainingsplan must open that plan's detail, not its neighbour's, and the plan
/// finder must open from the list. Offline through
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

    func testPlanFinderOpensFromTheList() {
        let app = launch()
        openList(app)
        let finder = app.buttons["Plan finden"]
        XCTAssertTrue(finder.waitForExistence(timeout: 10), "Plan finden missing")
        finder.tap()
        XCTAssertTrue(app.navigationBars["Trainingsplan finden"].waitForExistence(timeout: 10), "Plan finden opened another page")
    }

    private func launch(demo: String = "programs") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        return app
    }

    private func openList(_ app: XCUIApplication) {
        navOpenTab(app, "Plan")
        let allPlans = app.buttons["Trainingsplan wählen"]
        XCTAssertTrue(allPlans.waitForExistence(timeout: 10), "Trainingsplan wählen entry missing")
        allPlans.tap()
        XCTAssertFalse(app.navigationBars["Training planen"].exists)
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
