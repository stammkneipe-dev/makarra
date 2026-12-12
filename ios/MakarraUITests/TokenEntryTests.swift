import XCTest
import UIKit

@MainActor
final class TokenEntryTests: XCTestCase {
    private let dummy = "ft_" + String(repeating: "A", count: 43)

    override func setUp() {
        continueAfterFailure = false
    }

    override func tearDown() async throws {
        await MainActor.run { UIPasteboard.general.items = [] }
    }

    func testPasteAfterLaunch() {
        let app = launch()
        UIPasteboard.general.string = dummy
        verifyPaste(app)
    }

    func testPasteBeforeLaunch() {
        UIPasteboard.general.string = dummy
        let app = launch()
        verifyPaste(app)
    }

    func testTypingEnablesSignIn() {
        let app = launch()
        let field = tokenField(app)
        XCTAssertTrue(field.exists)
        field.tap()
        field.typeText(dummy)
        XCTAssertTrue(NSPredicate(format: "value == %@", dummy).evaluate(with: field))
        XCTAssertTrue(app.buttons["Mit Token anmelden"].exists)
        XCTAssertTrue(app.buttons["Mit Token anmelden"].isEnabled)
    }

    func testSystemPasteEnablesSignIn() {
        let app = launch()
        UIPasteboard.general.string = dummy
        let field = tokenField(app)
        XCTAssertTrue(field.exists)
        field.tap()
        field.press(forDuration: 1.2)
        let labels = NSPredicate(format: "label IN %@", ["Einsetzen", "Einfügen", "Paste"])
        let menuItem = app.menuItems.matching(labels).firstMatch
        let button = app.buttons.matching(labels).firstMatch
        if menuItem.waitForExistence(timeout: 2) {
            menuItem.tap()
        } else {
            XCTAssertTrue(button.waitForExistence(timeout: 2))
            button.tap()
        }
        XCTAssertTrue(NSPredicate(format: "value == %@", dummy).evaluate(with: field))
        XCTAssertTrue(app.buttons["Mit Token anmelden"].exists)
        XCTAssertTrue(app.buttons["Mit Token anmelden"].isEnabled)
    }

    private func launch() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "signed-out"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        XCTAssertTrue(app.buttons["Mit stammkneipe-Konto anmelden"].waitForExistence(timeout: 10))
        let disclosure = app.buttons["Mit API-Token anmelden"]
        XCTAssertTrue(disclosure.exists)
        disclosure.tap()
        XCTAssertTrue(app.buttons["Aus Zwischenablage einfügen"].waitForExistence(timeout: 3))
        XCTAssertTrue(app.buttons["Mit Token anmelden"].exists)
        return app
    }

    private func tokenField(_ app: XCUIApplication) -> XCUIElement {
        let field = app.textFields["API-Token"]
        return field.exists ? field : app.textViews["API-Token"]
    }

    private func verifyPaste(_ app: XCUIApplication) {
        XCTAssertTrue(UIPasteboard.general.string == dummy, "Dummy pasteboard content unavailable")
        app.buttons["Aus Zwischenablage einfügen"].tap()
        let login = app.buttons["Mit Token anmelden"]
        let ready = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "exists == true AND enabled == true"), object: login
        )
        let outcome = XCTWaiter.wait(for: [ready], timeout: 4)
        XCTAssertEqual(outcome, .completed, "Paste did not leave an enabled sign-in button")
        let field = tokenField(app)
        XCTAssertTrue(field.exists)
        XCTAssertTrue(NSPredicate(format: "value == %@", dummy).evaluate(with: field))
    }
}
