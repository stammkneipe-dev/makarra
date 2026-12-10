import XCTest

/// Issue #204: Xcode's accessibility audit on every main screen, launched offline through
/// `DemoLaunch` (MAKARRA_DEMO) so no server, keychain or Health prompt is involved.
@MainActor
final class AccessibilityAuditTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = true
    }

    func testLogin() throws {
        let app = launch(.signedOut)
        XCTAssertTrue(app.buttons["Mit stammkneipe-Konto anmelden"].waitForExistence(timeout: 10))
        try audit(app, "Login")
    }

    func testKraftEmpty() throws {
        let app = launch(.empty)
        XCTAssertTrue(app.staticTexts["Heute ist nichts geplant"].waitForExistence(timeout: 10))
        try audit(app, "Kraft leer")
    }

    /// The live workout with its rest bar and the floating "Satz erledigt" button, then the finish alert.
    func testLiveWorkout() throws {
        let app = launch(.live)
        XCTAssertTrue(app.buttons["Überspringen"].waitForExistence(timeout: 10))
        // The floating "Satz erledigt" button reads as "<Übung> · Satz 2 erledigen".
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Bankdrücken' AND label ENDSWITH 'erledigen'")).firstMatch.exists)
        try audit(app, "Kraft live")

        let finish = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Training beenden'")).element(boundBy: 0)
        app.swipeUp()
        XCTAssertTrue(finish.waitForExistence(timeout: 5))
        finish.tap()
        XCTAssertTrue(app.alerts["Training beenden?"].waitForExistence(timeout: 5))
        try audit(app, "Beenden bestätigen")
    }

    /// The live workout at the largest accessibility text size.
    func testLiveWorkoutAtAccessibilityXXXL() throws {
        let app = launch(.live, arguments: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
        XCTAssertTrue(app.buttons["Überspringen"].waitForExistence(timeout: 10))
        try audit(app, "Kraft live AX XXXL")
    }

    func testTracking() throws {
        let app = launch(.empty)
        openTab(app, "Tracking")
        for page in ["Gewicht", "Rad", "Schwimmen"] {
            let segment = app.segmentedControls.buttons[page]
            XCTAssertTrue(segment.waitForExistence(timeout: 10))
            segment.tap()
            XCTAssertTrue(app.cells.firstMatch.waitForExistence(timeout: 10), "Tracking \(page): no row\n\(app.debugDescription)")
            try audit(app, "Tracking \(page)")
        }
    }

    func testVerlaufAndWorkoutDetail() throws {
        let app = launch(.empty)
        openTab(app, "Verlauf")
        let row = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Bankdrücken'")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10), "Verlauf: no row\n\(app.debugDescription)")
        try audit(app, "Verlauf")

        row.tap()
        XCTAssertTrue(app.staticTexts["Bankdrücken"].waitForExistence(timeout: 10))
        try audit(app, "Training")
    }

    func testEinstellungen() throws {
        let app = launch(.empty)
        openTab(app, "Einstellungen")
        XCTAssertTrue(app.staticTexts["Profil"].waitForExistence(timeout: 10))
        try audit(app, "Einstellungen")
    }

    // MARK: - Helpers

    private enum Demo: String {
        case signedOut = "signed-out"
        case empty
        case live
    }

    private func launch(_ demo: Demo, arguments: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo.rawValue
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"] + arguments
        app.launch()
        return app
    }

    private func openTab(_ app: XCUIApplication, _ title: String) {
        let tab = app.tabBars.buttons[title]
        XCTAssertTrue(tab.waitForExistence(timeout: 10))
        tab.tap()
    }

    /// Fails on every issue whose screen and type `KnownAuditIssues` does not list, with the
    /// element's frame and the key that would list it.
    private func audit(_ app: XCUIApplication, _ screen: String) throws {
        try app.performAccessibilityAudit { issue in
            let key = KnownAuditIssues.key(screen: screen, type: issue.auditType.rawValue)
            guard !KnownAuditIssues.all.contains(key) else { return true }
            let frame = issue.element.map { "\($0.frame)" } ?? "no element"
            XCTFail("a11y-audit \(issue.compactDescription) at \(frame): \(issue.detailedDescription) | key: \(key)")
            return true
        }
    }
}
