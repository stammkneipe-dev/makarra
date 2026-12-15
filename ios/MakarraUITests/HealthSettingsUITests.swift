import XCTest

/// Einstellungen → Apple Health: the section explains what Makarra reads and writes, shows the
/// write status iOS reports, and offers both ways to (re)grant access. The system sheet is never
/// asserted: iOS shows it only for types not decided yet.
@MainActor
final class HealthSettingsUITests: XCTestCase {
    func testTheHealthSectionOffersBothWaysToGrantAccess() throws {
        for size in TextSize.allCases {
            let app = launch(size)
            openTab(app, "Einstellungen")
            // In list order, so each scroll only goes forward; a lazy list may drop rows above.
            let status = app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Schreiben:'")).firstMatch
            // One row per type: title and write status, the connection state once.
            let workouts = app.descendants(matching: .any)
                .matching(NSPredicate(format: "label BEGINSWITH 'Trainings, Schreiben:'")).firstMatch
            let rows: [(String, XCUIElement)] = [
                ("section header", app.staticTexts["Apple Health"]),
                ("workouts row", workouts),
                // The status lines always say what they are: write access, the only thing iOS reports.
                ("write status", status),
                ("ask again", app.buttons["Zugriff erneut anfragen"]),
                ("step path", app.staticTexts["Health-App öffnen → Teilen → Apps → Makarra"]),
            ]
            for (name, element) in rows {
                scroll(app, until: element)
                XCTAssertTrue(element.exists, "\(name) missing at \(size)")
            }
            app.terminate()
        }
    }

    // MARK: - Helpers

    /// Default text size and the largest accessibility size, where rows switch to their stacked layout.
    private enum TextSize: CaseIterable {
        case standard
        case accessibilityXXXL

        var arguments: [String] {
            switch self {
            case .standard: []
            case .accessibilityXXXL: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
            }
        }
    }

    private func launch(_ size: TextSize) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"] + size.arguments
        app.launch()
        return app
    }

    private func openTab(_ app: XCUIApplication, _ title: String) {
        let tab = app.tabBars.buttons[title]
        XCTAssertTrue(tab.waitForExistence(timeout: 10))
        tab.tap()
    }

    /// Drags up until `element` is mounted; the section sits far down the settings list.
    private func scroll(_ app: XCUIApplication, until element: XCUIElement) {
        for _ in 0..<20 where !element.exists {
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)))
        }
        usleep(300_000)
    }
}
