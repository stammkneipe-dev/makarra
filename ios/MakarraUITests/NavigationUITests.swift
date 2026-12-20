import XCTest

/// The four tabs, the profile corner and the two spontaneous starts after the navigation rework.
@MainActor
final class NavigationUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testFourTabsAndProfileReachEveryArea() {
        let app = launch(demo: "planned")
        for tab in ["Heute", "Plan", "Coach", "Fortschritt"] {
            XCTAssertTrue(app.tabBars.buttons[tab].waitForExistence(timeout: 10), "tab \(tab) missing")
        }

        app.tabBars.buttons["Plan"].tap()
        XCTAssertTrue(app.navigationBars["Plan"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Diese Woche"].waitForExistence(timeout: 10), "plan week missing")

        app.tabBars.buttons["Coach"].tap()
        XCTAssertTrue(app.textFields.firstMatch.waitForExistence(timeout: 10), "coach composer missing")

        app.tabBars.buttons["Fortschritt"].tap()
        XCTAssertTrue(app.segmentedControls.buttons["Übersicht"].waitForExistence(timeout: 10), "progress picker missing")

        app.buttons["open-profile"].tap()
        XCTAssertTrue(app.navigationBars["Profil"].waitForExistence(timeout: 10), "profile sheet missing")
        app.descendants(matching: .any)["profile.settings"].tap()
        XCTAssertTrue(app.navigationBars["Einstellungen"].waitForExistence(timeout: 10), "settings page missing")
    }

    func testEmptyTodaySendsPlanningToPlan() {
        let app = launch(demo: "empty")
        let plan = app.buttons["Training planen"]
        XCTAssertTrue(plan.waitForExistence(timeout: 10), "planning entry missing")
        plan.tap()
        XCTAssertTrue(app.navigationBars["Plan"].waitForExistence(timeout: 10), "did not switch to Plan")
    }

    func testSpontaneousTilesStartFreeAndOpenTheMuscleBuilder() {
        let app = launch(demo: "empty")
        let free = app.buttons["start-free"]
        XCTAssertTrue(free.waitForExistence(timeout: 10), "free tile missing")
        free.tap()
        XCTAssertTrue(app.buttons["Trainingsoptionen"].waitForExistence(timeout: 10), "free workout did not start")
        app.terminate()

        let second = launch(demo: "empty")
        let muscles = second.buttons["open-muscle-builder"]
        XCTAssertTrue(muscles.waitForExistence(timeout: 10), "muscle tile missing")
        muscles.tap()
        XCTAssertTrue(
            second.staticTexts["Tippe auf Muskeln oder Namen."].waitForExistence(timeout: 10),
            "session builder did not open"
        )
    }

    private func launch(demo: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        return app
    }
}
