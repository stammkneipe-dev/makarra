import XCTest

/// Issue #204: Xcode's accessibility audit on every main screen, launched offline through
/// `DemoLaunch` (MAKARRA_DEMO) so no server, keychain or Health prompt is involved.
@MainActor
final class AccessibilityAuditTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = true
    }

    func testLogin() throws {
        for size in TextSize.allCases {
            let app = launch(.signedOut, size)
            XCTAssertTrue(app.buttons["Mit stammkneipe-Konto anmelden"].waitForExistence(timeout: 10))
            try audit(app, "Login", size)
        }
    }

    func testKraftEmpty() throws {
        for size in TextSize.allCases {
            let app = launch(.empty, size)
            XCTAssertTrue(app.staticTexts["Heute ist nichts geplant"].waitForExistence(timeout: 10))
            try audit(app, "Kraft leer", size)
        }
    }

    /// The live workout with its rest bar and the floating "Satz erledigt" button, then the finish
    /// alert. At accessibility sizes both share one row (#238).
    func testLiveWorkout() throws {
        for size in TextSize.allCases {
            let app = launch(.live, size)
            XCTAssertTrue(app.buttons["Überspringen"].waitForExistence(timeout: 10))
            // The floating "Satz erledigt" button reads as "<Übung> · Satz 2 erledigen".
            XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Bankdrücken' AND label ENDSWITH 'erledigen'")).firstMatch.exists)
            try audit(app, "Kraft live", size)

            let finish = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Training beenden'")).element(boundBy: 0)
            scroll(app, until: finish)
            finish.tap()
            XCTAssertTrue(app.alerts["Training beenden?"].waitForExistence(timeout: 5))
            try audit(app, "Beenden bestätigen", size)
        }
    }

    func testTracking() throws {
        for size in TextSize.allCases {
            let app = launch(.empty, size)
            openTab(app, "Tracking")
            for page in ["Gewicht", "Rad", "Schwimmen"] {
                let segment = app.segmentedControls.buttons[page]
                XCTAssertTrue(segment.waitForExistence(timeout: 10))
                segment.tap()
                XCTAssertTrue(app.cells.firstMatch.waitForExistence(timeout: 10), "Tracking \(page): no row\n\(app.debugDescription)")
                try audit(app, "Tracking \(page)", size)
            }
        }
    }

    func testVerlaufAndWorkoutDetail() throws {
        for size in TextSize.allCases {
            let app = launch(.empty, size)
            openTab(app, "Verlauf")
            let row = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Bankdrücken'")).firstMatch
            XCTAssertTrue(row.waitForExistence(timeout: 10), "Verlauf: no row\n\(app.debugDescription)")
            try audit(app, "Verlauf", size)

            row.tap()
            XCTAssertTrue(app.staticTexts["Bankdrücken"].waitForExistence(timeout: 10))
            try audit(app, "Training", size)
        }
    }

    func testEinstellungen() throws {
        for size in TextSize.allCases {
            let app = launch(.empty, size)
            openTab(app, "Einstellungen")
            XCTAssertTrue(app.staticTexts["Profil"].waitForExistence(timeout: 10))
            try audit(app, "Einstellungen", size)
        }
    }

    // MARK: - Helpers

    private enum Demo: String {
        case signedOut = "signed-out"
        case empty
        case live
    }

    /// Every screen is audited at the default size and at the largest accessibility size, where
    /// it switches to its stacked layout (#238).
    private enum TextSize: CaseIterable {
        case standard
        case accessibilityXXXL

        var arguments: [String] {
            switch self {
            case .standard: []
            case .accessibilityXXXL: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
            }
        }

        var screenSuffix: String {
            switch self {
            case .standard: ""
            case .accessibilityXXXL: " AX XXXL"
            }
        }
    }

    private func launch(_ demo: Demo, _ size: TextSize) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo.rawValue
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"] + size.arguments
        app.launch()
        return app
    }

    private func openTab(_ app: XCUIApplication, _ title: String) {
        let tab = app.tabBars.buttons[title]
        XCTAssertTrue(tab.waitForExistence(timeout: 10))
        tab.tap()
    }

    /// Drags from the middle of the screen, above the floating bar, until `element` can be tapped.
    private func scroll(_ app: XCUIApplication, until element: XCUIElement) {
        for _ in 0..<20 where !(element.exists && element.isHittable) {
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)))
        }
        // Hittable can mean a sliver above the floating bar, and a tap while the list still glides
        // only stops it: one more drag, then wait for the list to settle.
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)))
        var frame = element.frame
        for _ in 0..<10 {
            usleep(300_000)
            if element.frame == frame { break }
            frame = element.frame
        }
        XCTAssertTrue(element.isHittable, "not reached: \(element)\n\(app.debugDescription)")
    }

    /// Fails on every issue `KnownAuditIssues` does not list, with the element's frame and the key
    /// that would list it.
    private func audit(_ app: XCUIApplication, _ screen: String, _ size: TextSize) throws {
        let screen = screen + size.screenSuffix
        try app.performAccessibilityAudit { issue in
            let element = issue.element.map { node in
                node.identifier == "workout.rest-countdown" ? node.identifier : node.label
            }
            let key = KnownAuditIssues.key(screen: screen, type: issue.auditType.rawValue, element: element)
            guard !KnownAuditIssues.all.contains(key) else { return true }
            let frame = issue.element.map { "\($0.frame)" } ?? "no element"
            XCTFail("a11y-audit \(issue.compactDescription) at \(frame): \(issue.detailedDescription) | key: \(key)")
            return true
        }
    }
}
