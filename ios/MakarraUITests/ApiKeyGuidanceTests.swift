import XCTest

/// #259: the login screen explains that the app needs no API key, and the API-token screen links to
/// the MCP setup page. Offline through `MAKARRA_DEMO`, like the accessibility audit.
@MainActor
final class ApiKeyGuidanceTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testLoginExplainsApiKeysAreNotNeeded() {
        let app = launch("signed-out")
        let explanation = app.staticTexts.matching(
            NSPredicate(format: "label CONTAINS 'Für die App brauchst du keinen API-Schlüssel'")
        ).firstMatch
        XCTAssertTrue(explanation.waitForExistence(timeout: 10))
        keepShot(app, name: "login-api-key-explanation")
    }

    func testApiTokenScreenLinksMcpSetup() {
        let app = launch("empty")
        openTab(app, "Einstellungen")
        XCTAssertTrue(app.staticTexts["Profil"].waitForExistence(timeout: 10))
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'API-Token'")).firstMatch
        scroll(app, until: row)
        row.tap()

        let create = app.buttons["Coach-/MCP-Schlüssel im Browser erstellen"]
        XCTAssertTrue(create.waitForExistence(timeout: 5))
        let mcp = app.buttons["MCP einrichten"]
        XCTAssertTrue(mcp.exists)
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'stk_v1_'")).firstMatch.exists)
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'eigenen Schlüssel pro Coach-Bot'")).firstMatch.exists)
        keepShot(app, name: "api-token-mcp-setup")
    }

    // MARK: - Helpers

    private func launch(_ demo: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        return app
    }

    private func openTab(_ app: XCUIApplication, _ title: String) {
        let tab = app.tabBars.buttons[title]
        XCTAssertTrue(tab.waitForExistence(timeout: 10))
        tab.tap()
    }

    private func scroll(_ app: XCUIApplication, until element: XCUIElement) {
        for _ in 0..<20 where !(element.exists && element.isHittable) {
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)))
        }
        XCTAssertTrue(element.isHittable, "not reached: \(element)\n\(app.debugDescription)")
    }

    private func keepShot(_ app: XCUIApplication, name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = name
        shot.lifetime = .keepAlways
        add(shot)
    }
}
