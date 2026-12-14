import XCTest

/// Issue #276: the ⋯ menu of a live exercise opens the swap sheet and picking a suggestion
/// replaces the exercise in the workout.
@MainActor
final class ExerciseSwapTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func launch() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "live"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        XCTAssertTrue(app.buttons["Überspringen"].waitForExistence(timeout: 10))
        return app
    }

    func testSwapsAnExerciseFromTheMenu() {
        let app = launch()
        let menu = app.buttons["Optionen für Bankdrücken"].firstMatch
        XCTAssertTrue(menu.waitForExistence(timeout: 5))
        menu.tap()
        let swap = app.buttons["Übung tauschen"].firstMatch
        XCTAssertTrue(swap.waitForExistence(timeout: 5))
        swap.tap()

        let title = app.navigationBars["Übung tauschen"].firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        let suggestion = app.buttons["swap-exercise-incline-dumbbell-press"].firstMatch
        XCTAssertTrue(suggestion.waitForExistence(timeout: 5))
        suggestion.tap()

        let closed = expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: title)
        wait(for: [closed], timeout: 5)
        XCTAssertTrue(app.staticTexts["Schrägbankdrücken"].firstMatch.waitForExistence(timeout: 5))
    }
}
