import XCTest

/// The set adjuster of the live workout: it replaces the rest bar and "Satz erledigt" while a
/// chip is selected, closes on the chip again or a tap in the list, and the rest keeps running.
@MainActor
final class SetAdjusterTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func launch(rest seconds: Int? = nil, large: Bool = false, more: Int? = nil) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "live"
        if let seconds { app.launchEnvironment["MAKARRA_DEMO_REST"] = String(seconds) }
        if let more { app.launchEnvironment["MAKARRA_DEMO_EXERCISES"] = String(more) }
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        if large { app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"] }
        app.launch()
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 10))
        return app
    }

    /// Set 2's weight chip; set 1 is done, so this is the next set.
    private func weightChip(_ app: XCUIApplication) -> XCUIElement {
        app.buttons.matching(identifier: "Gewicht in Kilogramm").element(boundBy: 1)
    }

    private func adjusterTick(_ app: XCUIApplication) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label == 'Bankdrücken · Satz 2 erledigen'")).firstMatch
    }

    func testReplacesTheBarsAndClosesOnTheChip() {
        let app = launch()
        weightChip(app).tap()
        XCTAssertTrue(app.segmentedControls.firstMatch.waitForExistence(timeout: 3))
        XCTAssertFalse(app.buttons["Pause überspringen"].exists)
        XCTAssertTrue(app.staticTexts["Pause"].exists)
        app.buttons["1 Kilogramm mehr"].firstMatch.tap()
        XCTAssertEqual(weightChip(app).value as? String, "61 kg")
        weightChip(app).tap()
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 3))
        XCTAssertFalse(app.segmentedControls.firstMatch.exists)
    }

    /// #274: the tap-to-close gesture stays on the List while the adjuster is closed; it must not
    /// eat the first tap on a row's weight chip or check.
    func testRowControlsReactToTheFirstTapWhileClosed() {
        let app = launch()
        weightChip(app).tap()
        XCTAssertTrue(app.segmentedControls.firstMatch.waitForExistence(timeout: 3), "the weight chip needed a second tap")
        app.buttons["Schließen"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 3))

        let check = app.buttons["Satz 3 erledigen"].firstMatch
        XCTAssertTrue(check.waitForExistence(timeout: 3))
        check.tap()
        XCTAssertTrue(app.buttons["Satz 3 wieder öffnen"].firstMatch.waitForExistence(timeout: 3), "the check needed a second tap")
    }

    /// ADR-029/#314: the open barbell sets show their plates per side under the weight;
    /// the done set shows nothing, and the caption follows the adjuster live.
    func testPlatesPerSideInRowAndAdjuster() {
        let app = launch()
        let captions = app.otherElements.matching(NSPredicate(format: "label CONTAINS 'pro Seite'"))
        XCTAssertTrue(captions.firstMatch.waitForExistence(timeout: 5), "plates caption missing in the live row")
        // Set 1 is done and stays compact; sets 2 and 3 carry the hint.
        XCTAssertEqual(captions.count, 2)
        XCTAssertEqual(captions.firstMatch.label, "pro Seite 20 Kilogramm.")
        // The visible line names the unit and the reference (#314).
        XCTAssertEqual(app.staticTexts.matching(NSPredicate(format: "label == '20 kg pro Seite'")).count, 2)
        keepShot(app, name: "plates-live-row")
        weightChip(app).tap()
        XCTAssertTrue(app.segmentedControls.firstMatch.waitForExistence(timeout: 3))
        let adjuster = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'pro Seite'")).firstMatch
        XCTAssertTrue(adjuster.waitForExistence(timeout: 3), "plates caption missing in the adjuster")
        app.buttons["1 Kilogramm mehr"].firstMatch.tap()
        let nearest = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'nächstes Gewicht'")).firstMatch
        XCTAssertTrue(nearest.waitForExistence(timeout: 3), "nearest caption did not update live")
        keepShot(app, name: "plates-adjuster")
    }

    /// Issue #288: the row stays compact until the options button opens set type and RPE/RIR.
    func testEffortOptionsOpenFromTheSetRow() {
        let app = launch()
        let options = app.buttons.matching(identifier: "Satzeinstellungen").firstMatch
        XCTAssertTrue(options.waitForExistence(timeout: 5))
        let typeMenu = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Satztyp'")).firstMatch
        XCTAssertFalse(typeMenu.exists)
        options.tap()
        XCTAssertTrue(typeMenu.waitForExistence(timeout: 3))
        typeMenu.tap()
        XCTAssertTrue(app.buttons["Failure"].waitForExistence(timeout: 3))
        app.buttons["Failure"].tap()
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label CONTAINS 'Failure'")).firstMatch.waitForExistence(timeout: 3))
    }

    func testClosesOnATapInTheList() {
        let app = launch()
        weightChip(app).tap()
        XCTAssertTrue(app.segmentedControls.firstMatch.waitForExistence(timeout: 3))
        app.staticTexts["Rudern vorgebeugt"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 3))
    }

    func testCloseButtonDoesNotCompleteTheSet() {
        let app = launch()
        weightChip(app).tap()
        XCTAssertTrue(app.segmentedControls.firstMatch.waitForExistence(timeout: 3))
        let close = app.buttons["Schließen"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 3))
        // The 44pt frame lands a sub-pixel under 44 on fractional layouts (y = 509.67).
        XCTAssertGreaterThanOrEqual(close.frame.width, 43.99)
        XCTAssertGreaterThanOrEqual(close.frame.height, 43.99)
        keepShot(app, name: "compact-controls-editor")
        close.tap()
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 3))
        XCTAssertFalse(app.segmentedControls.firstMatch.exists)
        XCTAssertTrue(app.buttons["Satz 2 erledigen"].exists)
        XCTAssertFalse(app.buttons["Satz 2 wieder öffnen"].exists)
    }

    func testRestAndCompletionShareOneRow() {
        let app = launch()
        let skip = app.buttons["Pause überspringen"].firstMatch
        let complete = adjusterTick(app)
        XCTAssertTrue(complete.exists)
        XCTAssertLessThanOrEqual(abs(skip.frame.midY - complete.frame.midY), 12)
        XCTAssertLessThanOrEqual(max(skip.frame.maxY, complete.frame.maxY) - min(skip.frame.minY, complete.frame.minY), 80)
        keepShot(app, name: "compact-controls-normal")
    }

    private func keepShot(_ app: XCUIApplication, name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = name
        shot.lifetime = .keepAlways
        add(shot)
    }

    /// #313: at accessibility sizes the timer goes above the action, which keeps its full set
    /// name instead of shrinking to an icon.
    func testTheGoalStaysVisibleAtAccessibilitySizes() {
        let app = launch(rest: 1200, large: true)
        let tile = app.otherElements["workout.rest-controls"].firstMatch
        let countdown = app.staticTexts["workout.rest-countdown"].firstMatch
        let complete = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Bankdrücken · Satz 2'")).firstMatch
        XCTAssertTrue(tile.waitForExistence(timeout: 5))
        XCTAssertTrue(countdown.exists)
        XCTAssertTrue(complete.waitForExistence(timeout: 5))
        XCTAssertGreaterThanOrEqual(complete.frame.minY, tile.frame.maxY - 1, "the action should sit under the timer")
        XCTAssertLessThanOrEqual(complete.frame.maxY, app.tabBars.firstMatch.frame.minY, "the action should not run under the tabs")
        keepShot(app, name: "compact-controls-stacked-ax")
    }

    func testLargeRestCountdownStaysInsideItsTile() {
        let standard = launch(rest: 1200)
        let normalHeight = standard.staticTexts["workout.rest-countdown"].firstMatch.frame.height
        XCTAssertGreaterThan(normalHeight, 0)
        standard.terminate()
        let app = launch(rest: 1200, large: true)
        let tile = app.otherElements["workout.rest-controls"].firstMatch
        let countdown = app.staticTexts["workout.rest-countdown"].firstMatch
        XCTAssertTrue(tile.exists)
        XCTAssertTrue(countdown.exists)
        XCTAssertGreaterThan(countdown.frame.height, normalHeight)
        keepShot(app, name: "compact-controls-long-rest-ax")
        XCTAssertGreaterThanOrEqual(countdown.frame.minX, tile.frame.minX - 1)
        XCTAssertLessThanOrEqual(countdown.frame.maxX, tile.frame.maxX + 1)
    }

    func testTickingClosesAndStartsTheNextRest() {
        let app = launch()
        weightChip(app).tap()
        adjusterTick(app).tap()
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 3))
        XCTAssertTrue(app.buttons["Satz 2 wieder öffnen"].exists)
    }

    /// At AX XXXL the adjuster covers most of the screen; the set being edited scrolls up above it.
    func testTheEditedSetStaysAboveTheAdjuster() {
        let app = launch(large: true)
        let chips = app.buttons.matching(identifier: "Gewicht in Kilogramm")
        let bar = app.buttons["Pause überspringen"].frame.minY
        let low = (0..<chips.count).map { chips.element(boundBy: $0) }.last { $0.isHittable && $0.frame.maxY < bar }
        guard let low else { return XCTFail("no weight chip above the floating bar\n\(app.debugDescription)") }
        let label = low.value as? String
        low.tap()
        let picker = app.segmentedControls.firstMatch
        XCTAssertTrue(picker.waitForExistence(timeout: 3))
        sleep(1)
        let selected = chips.allElementsBoundByIndex.first { $0.isSelected }
        XCTAssertEqual(selected?.value as? String, label)
        // The adjuster's caption ("Rudern vorgebeugt · Satz 2") is its topmost line.
        let caption = app.staticTexts.matching(NSPredicate(format: "label CONTAINS ' · Satz '")).firstMatch
        XCTAssertTrue(caption.exists)
        XCTAssertLessThanOrEqual(selected?.frame.maxY ?? .infinity, caption.frame.minY, "edited set under the adjuster")
        keepShot(app, name: "compact-controls-editor-ax")
    }

    /// #274: a weight edit on a set below the fold must not throw the workout back to the top
    /// when the adjuster closes.
    func testEditingBelowTheFoldKeepsTheListInPlace() {
        let app = launch(more: 12)
        let chips = app.buttons.matching(identifier: "Gewicht in Kilogramm")
        // Übung 8 is far below the first screen; its sets weigh 45 kg.
        let target = chips.matching(NSPredicate(format: "value == '45 kg'")).firstMatch
        scroll(app, until: target)
        // The taller barbell rows (ADR-029) can leave the chip under the floating bar,
        // where a tap lands on the bar; one short drag clears it (bar top ~728).
        if target.frame.midY > 690 {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.55))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35)))
        }
        let hittable = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isHittable == true"), object: target)
        XCTAssertEqual(XCTWaiter().wait(for: [hittable], timeout: 3), .completed, "not reached: \(target.debugDescription)")
        target.tap()
        XCTAssertTrue(app.segmentedControls.firstMatch.waitForExistence(timeout: 3))
        let plus = app.buttons["1 Kilogramm mehr"].firstMatch
        let plusReady = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isHittable == true"), object: plus)
        XCTAssertEqual(XCTWaiter().wait(for: [plusReady], timeout: 3), .completed)
        plus.tap()
        let edited = chips.matching(NSPredicate(format: "value == '46 kg'")).firstMatch
        XCTAssertTrue(edited.waitForExistence(timeout: 3))
        // Closing used to change the List's identity; the recreated List started at the top.
        app.buttons["Schließen"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 3))
        // The plate caption (ADR-029) makes the rows above taller, so the edited chip can
        // sit just under the floating bar after closing; one swipe clears it. From the top
        // (the #274 bug) one swipe would not reach Übung 8 at all.
        if !edited.isHittable {
            app.swipeUp()
        }
        XCTAssertTrue(edited.isHittable, "the edited set scrolled away\n\(app.debugDescription)")
    }

    /// Drags the list up until `element` exists on screen and can be tapped.
    private func scroll(_ app: XCUIApplication, until element: XCUIElement, maxDrags: Int = 12) {
        for _ in 0..<maxDrags where !(element.exists && element.isHittable) {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)))
        }
    }

    /// The rest ends under the open adjuster: its "Pause" goes once `restElapsed` ran, which
    /// plays the cue (DemoLaunch logs it, category "demo"), and the adjuster stays open.
    func testTheRestEndsWhileAdjusting() {
        let app = launch(rest: 6)
        weightChip(app).tap()
        let pause = app.staticTexts["Pause"]
        XCTAssertTrue(pause.waitForExistence(timeout: 3))
        let ended = expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: pause)
        wait(for: [ended], timeout: 12)
        XCTAssertTrue(app.segmentedControls.firstMatch.exists)
        XCTAssertTrue(adjusterTick(app).exists)
    }
}
