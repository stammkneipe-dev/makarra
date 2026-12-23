import XCTest

@MainActor
final class CoachChatUITests: XCTestCase {
    private func launch(_ scene: String) -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        app.launchEnvironment["MAKARRA_DEMO_COACH"] = scene
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        app.launch()
        return app
    }

    func testAskAboutAnUnconfirmedPlan() {
        let app = launch("card")
        let confirm = app.buttons["Training einplanen"]
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        let field = app.textFields.firstMatch
        XCTAssertTrue(field.exists)
        XCTAssertTrue(field.isEnabled)
        field.tap()
        field.typeText("Warum drei Sätze?")
        app.buttons["Senden"].tap()
        let question = app.staticTexts["Warum drei Sätze?"]
        let reply = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Drei Sätze geben'")).firstMatch
        XCTAssertTrue(reply.waitForExistence(timeout: 3))
        // The software keyboard on a physical phone shortens the chat viewport; `app.swipeUp()`
        // starts inside that keyboard and does not scroll, so drag from above it.
        for _ in 0..<6 where !reply.isHittable {
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35))
            start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.1)))
        }
        XCTAssertTrue(reply.isHittable)
        XCTAssertTrue(confirm.isEnabled)
        XCTAssertLessThan(confirm.frame.maxY, question.frame.minY)
        XCTAssertLessThan(question.frame.maxY, reply.frame.minY)
    }

    func testRevisionLeavesOneActionAndKeepsTheNextDraft() {
        let app = launch("followup")
        let send = app.buttons["Senden"]
        XCTAssertTrue(send.waitForExistence(timeout: 5))
        send.tap()
        let revised = app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'Kniebeugen: 2'")).firstMatch
        XCTAssertTrue(revised.waitForExistence(timeout: 4))
        XCTAssertTrue(revised.isHittable)
        XCTAssertEqual(app.buttons.matching(identifier: "Training einplanen").count, 1)
        let field = app.textFields.firstMatch
        field.tap()
        field.typeText("Und morgen?")
        let discard = app.buttons["Verwerfen"]
        if !discard.isHittable { app.swipeUp() }
        discard.tap()
        XCTAssertTrue(app.buttons["Vorschlag verworfen"].waitForExistence(timeout: 3))
        XCTAssertEqual(field.value as? String, "Und morgen?")
        XCTAssertTrue(send.isEnabled)
    }

    func testReadLongProposalBeforeConfirming() {
        let app = launch("week")
        let review = app.buttons["Vorschlag ansehen"]
        XCTAssertTrue(review.waitForExistence(timeout: 5))
        let reply = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Wie passt das'")).firstMatch
        XCTAssertTrue(reply.isHittable)
        let confirm = app.buttons["Training einplanen"]
        XCTAssertFalse(confirm.exists)
        review.tap()
        XCTAssertTrue(confirm.waitForExistence(timeout: 3))
        XCTAssertTrue(app.textFields.firstMatch.isEnabled)
    }
}
