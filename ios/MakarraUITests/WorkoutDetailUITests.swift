import XCTest

@MainActor
final class WorkoutDetailUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testSetActionsAndDoneReturnToTheLoggedWorkout() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        navOpen(app, "Verlauf")
        let workout = app.buttons["history.workout"].firstMatch
        XCTAssertTrue(workout.waitForExistence(timeout: 10))
        workout.tap()
        let edit = app.buttons["Bearbeiten"].firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 10))
        edit.tap()

        let notes = app.textFields["Notizen"]
        XCTAssertTrue(notes.waitForExistence(timeout: 5))
        XCTAssertEqual(String(describing: notes.value ?? ""), "Oberkörper A")
        let weight = app.textFields["Gewicht Satz 1 in Kilogramm"]
        XCTAssertTrue(weight.waitForExistence(timeout: 5))
        XCTAssertEqual(String(describing: weight.value ?? ""), "60")
        let options = app.buttons["workout.set.actions"].firstMatch
        options.tap()
        XCTAssertTrue(app.buttons["Als Aufwärmsatz"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Löschen"].exists)
        XCTAssertTrue(app.buttons["RPE"].exists)
        XCTAssertTrue(app.buttons["RIR"].exists)
        app.navigationBars.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()

        app.buttons["Fertig"].firstMatch.tap()
        XCTAssertTrue(edit.waitForExistence(timeout: 5))
        XCTAssertFalse(weight.exists)
        XCTAssertTrue(app.staticTexts["Bankdrücken"].exists)
        app.buttons["workout.more"].tap()
        app.buttons["Löschen"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Training löschen?"].waitForExistence(timeout: 5))
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7)).tap()
        XCTAssertTrue(app.staticTexts["Training löschen?"].waitForNonExistence(timeout: 5))
        XCTAssertTrue(edit.waitForExistence(timeout: 5))
    }
}