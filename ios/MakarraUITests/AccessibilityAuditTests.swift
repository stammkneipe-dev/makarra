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
            XCTAssertTrue(app.buttons["Anmelden oder registrieren"].waitForExistence(timeout: 10))
            try audit(app, "Login", size)
        }
    }

    /// Every step of the Einführung (#first-run), including the Health primer and the plan choice.
    func testFirstRun() throws {
        for size in TextSize.allCases {
            let app = launch(.onboarding, size)
            let next = app.buttons["first-run-next"]
            let selfPlan = app.buttons["Selbst planen"]

            XCTAssertTrue(next.waitForExistence(timeout: 10))
            try audit(app, "Einführung 1", size)
            next.tap()

            XCTAssertTrue(app.staticTexts["Apple Health"].waitForExistence(timeout: 5))
            try audit(app, "Einführung 2", size)
            next.tap()
            XCTAssertTrue(next.waitForExistence(timeout: 5))
            next.tap()

            XCTAssertTrue(app.staticTexts["Wie willst du planen?"].waitForExistence(timeout: 5))
            try audit(app, "Einführung 3", size)
            for _ in 0..<6 where !selfPlan.isHittable { app.swipeUp() }
            selfPlan.tap()

            XCTAssertTrue(app.staticTexts["Wie oft pro Woche?"].waitForExistence(timeout: 5))
            try audit(app, "Einführung 4", size)
            for _ in 0..<6 where !next.isHittable { app.swipeUp() }
            next.tap()

            XCTAssertTrue(app.staticTexts["Erfahrung und Geräte"].waitForExistence(timeout: 5))
            try audit(app, "Einführung 5", size)
            for _ in 0..<6 where !next.isHittable { app.swipeUp() }
            next.tap()

            XCTAssertTrue(app.staticTexts["Dein Plan"].waitForExistence(timeout: 5))
            try audit(app, "Einführung 6", size)
        }
    }

    func testKraftEmpty() throws {
        for size in TextSize.allCases {
            let app = launch(.empty, size)
            XCTAssertTrue(app.staticTexts["Nichts geplant"].waitForExistence(timeout: 10))
            try audit(app, "Kraft leer", size)
        }
    }

    /// An endurance-only day: the read-only endurance card with steps and totals, at both sizes.
    func testEnduranceCard() throws {
        for size in TextSize.allCases {
            let app = launch(.endurance, size)
            XCTAssertTrue(app.staticTexts["Ausdauer"].waitForExistence(timeout: 10))
            // At AX sizes the card is taller than the viewport; scroll to its end like a reader.
            if size == .accessibilityXXXL {
                for _ in 0..<12 { app.swipeUp() }
                app.swipeDown()
                usleep(500_000)
            }
            try audit(app, "Heute Ausdauer", size)
        }
    }

    /// The live workout with its rest bar and the floating "Satz erledigt" button, then the finish
    /// alert. At accessibility sizes both share one row (#238).
    func testLiveWorkout() throws {
        for size in TextSize.allCases {
            let app = launch(.live, size)
            XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 10))
            // The floating "Satz erledigt" button reads as "<Übung> · Satz 2 erledigen".
            XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Bankdrücken' AND label ENDSWITH 'erledigen'")).firstMatch.exists)
            try audit(app, "Kraft live", size)

            // Ending early sits in the options menu (#317); the regular finish is the bar's own
            // action once every set is done, covered by FloatingActionTests.
            let options = app.buttons["Trainingsoptionen"]
            XCTAssertTrue(options.waitForExistence(timeout: 5))
            options.tap()
            let endEarly = app.buttons["Training vorzeitig beenden"]
            XCTAssertTrue(endEarly.waitForExistence(timeout: 5))
            endEarly.tap()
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

    func testProfileEditor() throws {
        for size in TextSize.allCases {
            let app = launch(.empty, size)
            navOpenProfilePage(app, "Profil und Ziel bearbeiten")
            XCTAssertTrue(app.staticTexts["Profil"].waitForExistence(timeout: 10))
            XCTAssertTrue(app.textFields["Anzeigename"].waitForExistence(timeout: 10))
            try audit(app, "Profil und Ziel bearbeiten", size)
        }
    }

    func testEinstellungen() throws {
        for size in TextSize.allCases {
            let app = launch(.empty, size)
            openTab(app, "Einstellungen")
            XCTAssertTrue(app.navigationBars["Einstellungen"].waitForExistence(timeout: 10))
            XCTAssertTrue(app.buttons["KI-Coach"].isHittable)
            try audit(app, "Einstellungen", size)

            // "Über & Diagnose" functionally: every row label scrolls by, "Kopieren" copies.
            // No audit in the scrolled position: at every scroll offset tried, rows clipped
            // under the navigation/tab bars fail contrast sampled against the blur, attributed
            // to untouched rows too (Abmelden, app name), so it proves nothing about this
            // section; the top-of-screen audit above covers the shared styles instead.
            let header = app.staticTexts["Über & Diagnose"]
            scroll(app, until: header)
            XCTAssertTrue(header.exists)
            for label in ["App", "Watch-App", "Watch verbunden", "Server", "Letzte Synchronisierung",
                          "Ausstehende Sendungen", "Geparkte Sendungen", "Anmeldung", "iOS", "Gerät"] {
                // A LabeledContent row is one StaticText ("App, 1.1 (1)"), not a label StaticText.
                let row = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", label + ",")).firstMatch
                scrollUntilExists(app, row)
                XCTAssertTrue(row.exists, label)
            }
            let copy = app.buttons["settings.diagnostics.copy"]
            scroll(app, until: copy)
            XCTAssertTrue(copy.waitForExistence(timeout: 5))
            copy.tap()
            XCTAssertTrue(copy.wait(for: \.label, toEqual: "Kopiert", timeout: 5))
            // The copied text itself is asserted secret-free in MakarraTests/DiagnosticsTests:
            // the test process cannot read the app's pasteboard on this iOS/simulator.
            let footer = app.staticTexts["Enthält kein Token, keine E-Mail und keine Nutzer-ID."]
            scroll(app, until: footer)
            XCTAssertTrue(footer.exists)
        }
    }

    // MARK: - Helpers

    private enum Demo: String {
        case signedOut = "signed-out"
        case empty
        case endurance
        case live
        case onboarding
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
        navOpen(app, title)
    }

    /// Drags up until `element` is mounted. Unlike `scroll` it needs no hittability: a row
    /// already half off the top edge never becomes hittable by dragging further up.
    private func scrollUntilExists(_ app: XCUIApplication, _ element: XCUIElement) {
        for _ in 0..<20 where !element.exists {
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2)))
        }
        usleep(300_000)
    }

    /// Drags from the middle of the screen, above the floating bar, until `element` can be tapped.
    private func scroll(_ app: XCUIApplication, until element: XCUIElement) {
        for _ in 0..<40 where !(element.exists && element.isHittable) {
            drag(app, from: 0.5, to: 0.2)
        }
        // Hittable can mean a sliver above the floating bar, and a tap while the list still glides
        // only stops it: one more drag, then wait for the list to settle.
        drag(app, from: 0.5, to: 0.2)
        var frame = element.frame
        for _ in 0..<10 {
            usleep(300_000)
            if element.frame == frame { break }
            frame = element.frame
        }
        // That extra drag can push a row past the top edge on a long list, and dragging up never
        // brings it back: drag down while it sits above the screen.
        for _ in 0..<5 where element.exists && !element.isHittable && element.frame.minY < 60 {
            drag(app, from: 0.3, to: 0.6)
        }
        XCTAssertTrue(element.isHittable, "not reached: \(element)\n\(app.debugDescription)")
    }

    private func drag(_ app: XCUIApplication, from: CGFloat, to: CGFloat) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: from))
        start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: to)))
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
