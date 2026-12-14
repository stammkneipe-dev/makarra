import XCTest

/// ADR-029 screenshots: the plates settings section in the demo (offline through `MAKARRA_DEMO`).
@MainActor
final class PlatesUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testPlatesSettingsSection() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "live"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        XCTAssertTrue(app.buttons["Überspringen"].waitForExistence(timeout: 10))

        let settings = app.tabBars.buttons["Einstellungen"]
        XCTAssertTrue(settings.waitForExistence(timeout: 5))
        settings.tap()

        let header = app.staticTexts["Hantelscheiben"]
        XCTAssertTrue(header.waitForExistence(timeout: 5), "Hantelscheiben section missing")
        let toggle = app.switches["25 kg"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 5), "plate toggle missing")
        keepShot(app, name: "plates-settings")
    }

    /// The same screens in dark mode (ADR-029): plate colors carry light/dark variants.
    func testPlatesDarkMode() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "live"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-AppleInterfaceStyle", "Dark"]
        app.launch()
        XCTAssertTrue(app.buttons["Überspringen"].waitForExistence(timeout: 10))

        let caption = app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'pro Seite'")).firstMatch
        XCTAssertTrue(caption.waitForExistence(timeout: 5), "plates caption missing in dark mode")
        keepShot(app, name: "plates-live-row-dark")

        app.tabBars.buttons["Einstellungen"].tap()
        XCTAssertTrue(app.staticTexts["Hantelscheiben"].waitForExistence(timeout: 5))
        keepShot(app, name: "plates-settings-dark")
    }

    private func keepShot(_ app: XCUIApplication, name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
