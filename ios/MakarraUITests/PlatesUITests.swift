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
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 10))

        let settings = app.tabBars.buttons["Einstellungen"]
        XCTAssertTrue(settings.waitForExistence(timeout: 5))
        settings.tap()

        let header = app.staticTexts["Hantelscheiben"]
        for _ in 0..<6 where !header.exists {
            app.swipeUp()
        }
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
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 10))

        let caption = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'pro Seite'")).firstMatch
        XCTAssertTrue(caption.waitForExistence(timeout: 5), "plates caption missing in dark mode")
        keepShot(app, name: "plates-live-row-dark")

        app.tabBars.buttons["Einstellungen"].tap()
        let darkHeader = app.staticTexts["Hantelscheiben"]
        for _ in 0..<6 where !darkHeader.exists {
            app.swipeUp()
        }
        XCTAssertTrue(darkHeader.waitForExistence(timeout: 5))
        keepShot(app, name: "plates-settings-dark")
    }

    /// The same screens in light mode: white and silver plates keep their 1 px outline.
    func testPlatesLightMode() {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "live"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-AppleInterfaceStyle", "Light"]
        app.launch()
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 10))

        let caption = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'pro Seite'")).firstMatch
        XCTAssertTrue(caption.waitForExistence(timeout: 5), "plates caption missing in light mode")
        keepShot(app, name: "plates-live-row-light")

        app.tabBars.buttons["Einstellungen"].tap()
        let lightHeader = app.staticTexts["Hantelscheiben"]
        for _ in 0..<6 where !lightHeader.exists {
            app.swipeUp()
        }
        XCTAssertTrue(lightHeader.waitForExistence(timeout: 5))
        keepShot(app, name: "plates-settings-light")
    }

    private func keepShot(_ app: XCUIApplication, name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
