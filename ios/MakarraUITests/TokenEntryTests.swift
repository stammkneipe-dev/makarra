import XCTest
import UIKit

@MainActor
final class TokenEntryTests: XCTestCase {
    private let dummy = "ft_" + String(repeating: "A", count: 43)

    override func setUp() {
        continueAfterFailure = false
    }

    override func tearDown() async throws {
        #if targetEnvironment(simulator)
        await MainActor.run { UIPasteboard.general.items = [] }
        #endif
    }

    /// Seeding UIPasteboard from the test runner only works in the simulator; physical devices
    /// reject or ignore it ("Dummy pasteboard content unavailable").
    private func requireSimulatorPasteboard() throws {
        #if !targetEnvironment(simulator)
        throw XCTSkip("UIPasteboard seeding requires the simulator; physical devices cannot seed the pasteboard from an XCUITest.")
        #endif
    }

    func testPasteAfterLaunch() throws {
        try requireSimulatorPasteboard()
        let app = launch()
        UIPasteboard.general.string = dummy
        verifyPaste(app)
    }

    func testPasteBeforeLaunch() throws {
        try requireSimulatorPasteboard()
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
        waitFor(field, NSPredicate(format: "value == %@", dummy))
        waitFor(app.buttons["Mit Token anmelden"], NSPredicate(format: "exists == true AND enabled == true"))
    }

    func testSystemPasteEnablesSignIn() throws {
        try requireSimulatorPasteboard()
        let app = launch()
        UIPasteboard.general.string = dummy
        let field = tokenField(app)
        XCTAssertTrue(field.exists)
        field.tap()
        field.press(forDuration: 1.2)
        let labels = NSPredicate(format: "label IN %@", ["Einsetzen", "Einfügen", "Paste"])
        let menuItem = app.menuItems.matching(labels).firstMatch
        let button = app.buttons.matching(labels).firstMatch
        // The edit menu animates in and can be slow on a loaded machine (parallel builds).
        let paste = menuItem.waitForExistence(timeout: 5) ? menuItem : button
        XCTAssertTrue(paste.waitForExistence(timeout: 5), "no paste item in the edit menu")
        paste.tap()
        waitFor(field, NSPredicate(format: "value == %@", dummy))
        waitFor(app.buttons["Mit Token anmelden"], NSPredicate(format: "exists == true AND enabled == true"))
    }

    private func launch() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "signed-out"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        XCTAssertTrue(app.buttons["Anmelden oder registrieren"].waitForExistence(timeout: 10))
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
        waitFor(login, NSPredicate(format: "exists == true AND enabled == true"), timeout: 4, "Paste did not leave an enabled sign-in button")
        let field = tokenField(app)
        XCTAssertTrue(field.exists)
        waitFor(field, NSPredicate(format: "value == %@", dummy))
    }

    /// The field's value and the sign-in button's enabled state land a runloop turn after the text
    /// does. Reading them right away is one snapshot from before that update, which fails under a
    /// loaded machine (parallel builds); wait for the UI instead of asserting on one snapshot.
    private func waitFor(_ element: XCUIElement, _ predicate: NSPredicate, timeout: TimeInterval = 5, _ message: String = "") {
        let expectation = XCTNSPredicateExpectation(predicate: predicate, object: element)
        let outcome = XCTWaiter.wait(for: [expectation], timeout: timeout)
        XCTAssertEqual(outcome, .completed, message.isEmpty ? "\(element) never matched \(predicate)" : message)
    }
}
