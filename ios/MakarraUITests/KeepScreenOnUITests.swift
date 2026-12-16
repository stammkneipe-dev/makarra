import XCTest

/// #373: the keep-screen-on row toggles in Einstellungen → Training, and the live workout's
/// options menu writes the same device setting. The default (off) is asserted in
/// MakarraTests/KeepScreenOnTests; these tests relaunch to read the persisted value, because the
/// settings list can still show the old switch value right after a write elsewhere.
@MainActor
final class KeepScreenOnUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testSettingRowPersistsItsChange() {
        let app = launch(.empty)
        let before = settingsValue(app)

        let toggle = app.switches["settings.keep-screen-on"]
        scroll(app, until: toggle)
        tap(toggle)
        usleep(1_000_000)

        app.terminate()
        app.launch()
        let after = settingsValue(app)
        XCTAssertNotEqual(after, before)

        // Leave the device setting as it was for the next run.
        let setting = app.switches["settings.keep-screen-on"]
        scroll(app, until: setting)
        tap(setting)
    }

    /// Turning it over in Trainingsoptionen shows up in the settings row: one setting, two places.
    func testOptionsMenuWritesTheSameSetting() {
        let app = launch(.live)
        let before = settingsValue(app)

        openLiveWorkout(app)
        let options = app.buttons["Trainingsoptionen"]
        XCTAssertTrue(options.waitForExistence(timeout: 10))
        options.tap()
        let menuToggle = app.buttons["workout.keep-screen-on"]
        XCTAssertTrue(menuToggle.waitForExistence(timeout: 5), "options entry missing\n\(app.debugDescription)")
        menuToggle.tap()
        usleep(1_000_000)

        app.terminate()
        app.launch()
        let after = settingsValue(app)
        XCTAssertNotEqual(after, before, "options menu did not write the shared setting")

        // Leave the device setting as it was for the next run.
        let setting = app.switches["settings.keep-screen-on"]
        scroll(app, until: setting)
        tap(setting)
    }

    // MARK: - Helpers

    private enum Demo: String {
        case empty
        case live
    }

    private func launch(_ demo: Demo) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo.rawValue
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        return app
    }

    /// Back to the running workout: the Kraft tab, or the workout accessory when the scrolled
    /// settings list has minimized the tab bar down to the selected tab and the accessory.
    private func openLiveWorkout(_ app: XCUIApplication) {
        let kraft = app.tabBars.buttons["Kraft"]
        if kraft.exists {
            kraft.tap()
            return
        }
        // Minimized, the accessory fills the middle of the tab bar; tap it there.
        let bar = app.tabBars.firstMatch
        XCTAssertTrue(bar.waitForExistence(timeout: 5), "no tab bar\n\(app.debugDescription)")
        bar.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
    }

    /// A List Toggle's row only toggles when the switch itself is hit, not its label area.
    private func tap(_ toggle: XCUIElement) {
        toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap()
    }

    private func openTab(_ app: XCUIApplication, _ title: String) {
        let tab = app.tabBars.buttons[title]
        XCTAssertTrue(tab.waitForExistence(timeout: 10))
        tab.tap()
    }

    /// Opens Einstellungen, scrolls to the keep-screen-on row and returns its value.
    private func settingsValue(_ app: XCUIApplication) -> String? {
        openTab(app, "Einstellungen")
        let setting = app.switches["settings.keep-screen-on"]
        scroll(app, until: setting)
        XCTAssertTrue(setting.waitForExistence(timeout: 10))
        return setting.value as? String
    }

    /// Drags up until `element` is mounted and clear of the tab bar, which otherwise takes the tap.
    private func scroll(_ app: XCUIApplication, until element: XCUIElement) {
        let safeBottom = app.frame.height - 140
        for _ in 0..<25 where !(element.exists && element.isHittable && element.frame.maxY < safeBottom) {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)))
        }
        var frame = element.frame
        for _ in 0..<10 {
            usleep(300_000)
            if element.frame == frame { break }
            frame = element.frame
        }
        XCTAssertTrue(element.isHittable && element.frame.maxY < safeBottom, "not reached: \(element)\n\(app.debugDescription)")
    }
}
