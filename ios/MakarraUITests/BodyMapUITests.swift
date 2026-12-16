import XCTest

/// Issue #285: tapping muscles on the body map builds a session that starts as a live workout.
@MainActor
final class BodyMapUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func launch() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        return app
    }

    func testTappedMusclesProposeASessionThatStartsLive() {
        let app = launch()
        let open = app.buttons["open-session-builder"]
        XCTAssertTrue(open.waitForExistence(timeout: 15))
        open.tap()

        let chest = app.buttons["body-map-chest"]
        XCTAssertTrue(chest.waitForExistence(timeout: 5))
        chest.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()

        XCTAssertEqual(chest.value as? String, "ausgewählt")
        app.buttons["body-map-abs"].coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()

        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "bodymap"
        shot.lifetime = .keepAlways
        add(shot)

        let load = app.buttons["session-proposal-load"]
        XCTAssertTrue(load.waitForExistence(timeout: 5))
        load.tap()

        XCTAssertTrue(app.staticTexts["Bankdrücken"].firstMatch.waitForExistence(timeout: 10))

        let start = app.buttons["session-builder-start"]
        XCTAssertTrue(start.waitForExistence(timeout: 5))
        start.tap()

        // The normal live workout: the proposed exercises are the draft's entries.
        XCTAssertTrue(app.staticTexts["Bankdrücken"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Schrägbankdrücken"].firstMatch.waitForExistence(timeout: 5))
    }
}
