import XCTest

/// #119: „Daten exportieren“ no longer opens Safari; the JSON comes from `GET /api/export` and is
/// offered from one share sheet, offline through `MAKARRA_DEMO`.
@MainActor
final class ExportUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testExportOffersTheJsonFromTheShareSheet() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()

        let tab = app.tabBars.buttons["Einstellungen"]
        XCTAssertTrue(tab.waitForExistence(timeout: 10))
        tab.tap()

        let row = app.buttons["Daten exportieren"]
        scroll(app, until: row)
        row.tap()

        let filename = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'makarra-export-'")).firstMatch
        XCTAssertTrue(filename.waitForExistence(timeout: 5), "export filename missing")
        let share = app.buttons["Teilen"]
        XCTAssertTrue(share.exists, "share link missing")

        app.buttons["Fertig"].tap()
        XCTAssertFalse(share.waitForExistence(timeout: 1))
    }

    /// Drags up until `element` is mounted; the account section sits far down the settings list.
    private func scroll(_ app: XCUIApplication, until element: XCUIElement) {
        for _ in 0..<20 where !element.exists {
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)))
        }
        usleep(300_000)
    }
}
