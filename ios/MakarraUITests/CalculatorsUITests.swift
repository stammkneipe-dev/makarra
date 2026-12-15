import XCTest

/// Issue #290: the calculator card in the Kraft tab, launched offline through `MAKARRA_DEMO`.
@MainActor
final class CalculatorsUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testCalculatorCardShowsWilksDotsAndBmi() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Kraft"].waitForExistence(timeout: 10))

        let header = app.staticTexts["Rechner"]
        for _ in 0..<8 where !header.exists {
            app.swipeUp()
        }
        XCTAssertTrue(header.waitForExistence(timeout: 5), "Rechner section missing")

        type(app, label: "Gewicht", "80")
        type(app, label: "Größe", "180")
        type(app, label: "Alter", "30")
        type(app, label: "Leistung", "100")

        // The shared vectors' male-average case, shown with one decimal in de_DE.
        XCTAssertTrue(app.staticTexts["24,7"].waitForExistence(timeout: 5), "BMI missing")
        XCTAssertTrue(app.staticTexts["68,3"].exists, "Wilks missing")
        XCTAssertTrue(app.staticTexts["69,0"].exists, "DOTS missing")

        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = "calculators"
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func type(_ app: XCUIApplication, label: String, _ text: String) {
        let field = app.textFields[label]
        for _ in 0..<4 where !field.isHittable {
            app.swipeUp()
        }
        XCTAssertTrue(field.waitForExistence(timeout: 5), "\(label) field missing")
        field.tap()
        field.typeText(text)
    }
}
