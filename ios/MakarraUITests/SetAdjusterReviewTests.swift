import XCTest

@MainActor
final class SetAdjusterReviewTests: XCTestCase {
    func testCorrectingADoneSetKeepsTheEditorOpenAndTheSetDone() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "live"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        let done = app.buttons["Satz 1 wieder öffnen"]
        XCTAssertTrue(done.waitForExistence(timeout: 10))
        let weight = app.buttons.matching(identifier: "Gewicht in Kilogramm").element(boundBy: 0)
        weight.tap()
        let picker = app.segmentedControls.firstMatch
        XCTAssertTrue(picker.waitForExistence(timeout: 3))
        app.buttons["1 Kilogramm mehr"].firstMatch.tap()
        XCTAssertTrue(NSPredicate(format: "value == '61 kg'").evaluate(with: weight))
        let stillOpen = expectation(for: NSPredicate(format: "exists == true"), evaluatedWith: picker)
        wait(for: [stillOpen], timeout: 3)
        XCTAssertTrue(done.exists)
        app.buttons["1 Kilogramm mehr"].firstMatch.tap()
        XCTAssertTrue(NSPredicate(format: "value == '62 kg'").evaluate(with: weight))
        XCTAssertTrue(picker.exists)
        XCTAssertTrue(done.exists)
        app.buttons["Schließen"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 3))
        XCTAssertFalse(picker.exists)
        XCTAssertTrue(done.exists)
    }
}
