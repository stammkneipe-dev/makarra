import XCTest

/// Issue #285: tapping muscles on the body map builds a session that starts as a live workout.
@MainActor
final class BodyMapUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func launch(large: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        if large {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        }
        app.launch()
        let open = app.buttons["open-muscle-builder"]
        // At accessibility text sizes the spontaneous tiles sit below the empty-day section.
        if large {
            for _ in 0..<8 where !open.exists { app.swipeUp() }
        }
        XCTAssertTrue(open.waitForExistence(timeout: 15))
        open.tap()
        XCTAssertTrue(app.buttons["session-proposal-load"].waitForExistence(timeout: 5))
        return app
    }

    func testTappedMusclesProposeASessionThatStartsLive() throws {
        let app = launch()
        let load = app.buttons["session-proposal-load"]
        XCTAssertFalse(load.isEnabled)
        capture(app, "empty")
        try audit(app)

        let chest = app.buttons["body-map-chest"]
        XCTAssertTrue(chest.waitForExistence(timeout: 5))
        // Tap each figure, then verify the accessible controls reflect both touches.
        let hint = app.staticTexts["body-map-hint"]
        let middle = hint.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 1))
        middle.withOffset(CGVector(dx: -84, dy: 85)).tap()
        XCTAssertTrue(chest.isSelected)
        chest.tap()
        XCTAssertFalse(load.isEnabled)
        chest.tap()
        middle.withOffset(CGVector(dx: 84, dy: 95)).tap()
        XCTAssertTrue(app.buttons["body-map-back"].isSelected)
        app.buttons["body-map-abs"].tap()
        XCTAssertTrue(app.buttons["body-map-abs"].isSelected)
        capture(app, "selected")
        try audit(app)
        load.tap()

        XCTAssertTrue(app.staticTexts["Bankdrücken"].firstMatch.waitForExistence(timeout: 10))

        let start = app.buttons["session-builder-start"]
        XCTAssertTrue(start.waitForExistence(timeout: 5))
        capture(app, "review")
        try audit(app)
        start.tap()

        // The normal live workout: the proposed exercises are the draft's entries.
        XCTAssertTrue(app.staticTexts["Bankdrücken"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Schrägbankdrücken"].firstMatch.waitForExistence(timeout: 5))
    }

    func testProposalEditsSurviveReturningToTheSameMuscles() {
        let app = launch()
        app.buttons["body-map-back"].tap()
        let load = app.buttons["session-proposal-load"]
        load.tap()
        let row = app.buttons["Optionen für Rudern vorgebeugt"]
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        row.tap()
        app.buttons["Entfernen"].tap()
        XCTAssertTrue(row.waitForNonExistence(timeout: 5))

        app.navigationBars["Vorschlag"].buttons.firstMatch.tap()
        XCTAssertTrue(load.waitForExistence(timeout: 5))
        load.tap()
        let bench = app.buttons["Optionen für Bankdrücken"]
        XCTAssertTrue(bench.waitForExistence(timeout: 5))
        XCTAssertFalse(row.exists)
        bench.tap()
        app.buttons["Tauschen"].tap()
        choose("Rudern vorgebeugt", in: app)
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        XCTAssertFalse(bench.exists)
        app.buttons["Übung hinzufügen"].tap()
        choose("Bankdrücken", in: app)
        XCTAssertTrue(bench.waitForExistence(timeout: 5))
    }

    private func choose(_ name: String, in app: XCUIApplication) {
        let match = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
        XCTAssertTrue(match.waitForExistence(timeout: 5))
        match.tap()
    }

    func testLargestText() throws {
        let app = launch(large: true)
        let chest = app.buttons["body-map-chest"]
        for _ in 0..<4 where !chest.isHittable { app.swipeUp() }
        chest.tap()
        capture(app, "large")
        XCTAssertTrue(chest.isSelected)
        try audit(app)
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = name
        shot.lifetime = .keepAlways
        add(shot)
    }

    private func audit(_ app: XCUIApplication) throws {
        try app.performAccessibilityAudit { issue in
            XCTFail("\(issue.detailedDescription): \(issue.element?.label ?? "no element")")
            return true
        }
    }
}
