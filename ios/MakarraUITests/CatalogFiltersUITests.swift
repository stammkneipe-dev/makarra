import XCTest

/// #363 + #436: compact filters and the shared gym switcher in the live add picker and swap sheet.
@MainActor
final class CatalogFiltersUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func launch(
        gyms: Bool = true,
        failSwitch: Bool = false,
        oldCatalog: Bool = false,
        style: String = "Light"
    ) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "live"
        if gyms { app.launchEnvironment["MAKARRA_DEMO_GYMS"] = "two" }
        if failSwitch { app.launchEnvironment["MAKARRA_DEMO_GYM_FAIL"] = "1" }
        if oldCatalog { app.launchEnvironment["MAKARRA_DEMO_OLD_CATALOG"] = "1" }
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-AppleInterfaceStyle", style]
        app.launch()
        XCTAssertTrue(app.buttons["Pause überspringen"].waitForExistence(timeout: 10))
        return app
    }

    private func openPicker(_ app: XCUIApplication) {
        let add = app.buttons["Übung hinzufügen"].firstMatch
        XCTAssertTrue(add.waitForExistence(timeout: 5))
        add.tap()
        XCTAssertTrue(app.navigationBars["Übung hinzufügen"].waitForExistence(timeout: 5))
    }

    private func openSwap(_ app: XCUIApplication) {
        let menu = app.buttons["Optionen für Bankdrücken"].firstMatch
        XCTAssertTrue(menu.waitForExistence(timeout: 5))
        menu.tap()
        let swap = app.buttons["Übung tauschen"].firstMatch
        XCTAssertTrue(swap.waitForExistence(timeout: 5))
        swap.tap()
        XCTAssertTrue(app.navigationBars["Übung tauschen"].waitForExistence(timeout: 5))
    }

    private func searchField(_ app: XCUIApplication) -> XCUIElement {
        let field = app.searchFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        return field
    }

    private func clearSearch(_ app: XCUIApplication) {
        let field = searchField(app)
        field.tap()
        let value = (field.value as? String) ?? ""
        if !value.isEmpty {
            field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: value.count))
        }
    }

    /// Ends the active search presentation, then cancels the sheet.
    private func closeSheet(_ app: XCUIApplication) {
        let close = app.buttons["Schließen"].firstMatch
        if close.exists && close.isHittable { close.tap() }
        let cancel = app.buttons["sheet.cancel"].firstMatch
        XCTAssertTrue(cancel.waitForExistence(timeout: 5), "cancel missing")
        cancel.tap()
    }

    private func selectOption(_ app: XCUIApplication, menu: String, option: String) {
        let trigger = app.buttons[menu]
        XCTAssertTrue(trigger.waitForExistence(timeout: 5), "menu \(menu) missing")
        trigger.tap()
        let item = app.buttons[option].firstMatch
        XCTAssertTrue(item.waitForExistence(timeout: 5), "option \(option) missing")
        item.tap()
    }

    private func switchGym(_ app: XCUIApplication, to name: String) {
        let switcher = app.buttons["gym.switcher"]
        XCTAssertTrue(switcher.waitForExistence(timeout: 5))
        switcher.tap()
        let item = app.buttons[name].firstMatch
        XCTAssertTrue(item.waitForExistence(timeout: 5), "gym option \(name) missing")
        item.tap()
    }

    private func waitForGym(_ app: XCUIApplication, _ name: String) {
        let switcher = app.buttons["gym.switcher"]
        XCTAssertTrue(switcher.waitForExistence(timeout: 5))
        let predicate = NSPredicate(format: "value == %@", name)
        let expectation = XCTNSPredicateExpectation(predicate: predicate, object: switcher)
        XCTAssertEqual(XCTWaiter().wait(for: [expectation], timeout: 6), .completed, "gym stayed \(String(describing: switcher.value))")
    }

    private func waitForRow(_ app: XCUIApplication, _ id: String, timeout: TimeInterval = 5) -> XCUIElement {
        let row = app.buttons["exercise-row-\(id)"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: timeout), "row \(id) missing")
        return row
    }

    private func waitForLabel(_ element: XCUIElement, contains text: String) {
        let predicate = NSPredicate(format: "label CONTAINS %@", text)
        let expectation = XCTNSPredicateExpectation(predicate: predicate, object: element)
        XCTAssertEqual(XCTWaiter().wait(for: [expectation], timeout: 6), .completed, "label '\(element.label)' did not contain '\(text)'")
    }

    private func waitForLabelNotContains(_ element: XCUIElement, _ text: String) {
        let predicate = NSPredicate(format: "NOT (label CONTAINS %@)", text)
        let expectation = XCTNSPredicateExpectation(predicate: predicate, object: element)
        XCTAssertEqual(XCTWaiter().wait(for: [expectation], timeout: 6), .completed, "label '\(element.label)' still contained '\(text)'")
    }

    private func shot(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    func testCombinedFiltersOrAndClearAndEmptyState() {
        let app = launch()
        openPicker(app)
        _ = waitForRow(app, "barbell-bench-press-medium-grip")

        // Home is a temporary equipment filter using equipment_free only.
        app.buttons["exercise.filter.home"].tap()
        clearSearch(app)
        searchField(app).typeText("Bank")
        XCTAssertTrue(app.staticTexts["Keine Übung gefunden"].waitForExistence(timeout: 5))
        let resetAction = app.buttons["Filter zurücksetzen"].firstMatch
        XCTAssertTrue(resetAction.waitForExistence(timeout: 5))
        resetAction.tap()
        // Reset keeps the query.
        XCTAssertEqual(searchField(app).value as? String, "Bank")
        _ = waitForRow(app, "barbell-bench-press-medium-grip")
        XCTAssertFalse(app.buttons["exercise.filter.clear"].exists)

        // Combined equipment AND muscle, with OR within the muscle category.
        clearSearch(app)
        selectOption(app, menu: "exercise.filter.equipment", option: "Ohne Geräte")
        selectOption(app, menu: "exercise.filter.muscle", option: "Rumpf")
        _ = waitForRow(app, "plank")
        XCTAssertFalse(app.buttons["exercise-row-push-up"].exists)
        XCTAssertFalse(app.buttons["exercise-row-bench-dips"].exists)
        shot(app, "filters-combined")

        selectOption(app, menu: "exercise.filter.muscle", option: "Brust")
        _ = waitForRow(app, "push-up")
        _ = waitForRow(app, "plank")

        // OR within equipment: add dumbbells, so Kurzhantel press also appears with Brust.
        selectOption(app, menu: "exercise.filter.equipment", option: "Kurzhantel")
        _ = waitForRow(app, "incline-dumbbell-press")
        _ = waitForRow(app, "push-up")

        // Clear filters, then create an empty state with Home + Back and reset it.
        app.buttons["exercise.filter.clear"].tap()
        XCTAssertFalse(app.buttons["exercise.filter.clear"].exists)
        selectOption(app, menu: "exercise.filter.muscle", option: "Rücken")
        _ = waitForRow(app, "bent-over-barbell-row")
        app.buttons["exercise.filter.home"].tap()
        XCTAssertTrue(app.staticTexts["Keine Übung gefunden"].waitForExistence(timeout: 5))
        app.buttons["Filter zurücksetzen"].firstMatch.tap()
        _ = waitForRow(app, "bent-over-barbell-row")

        // Reopening the sheet drops the temporary filter state.
        closeSheet(app)
        openPicker(app)
        _ = waitForRow(app, "barbell-bench-press-medium-grip")
        XCTAssertFalse(app.buttons["exercise.filter.clear"].exists)
        XCTAssertFalse(app.buttons["exercise.filter.home"].isSelected)
    }

    func testGymSwitchPreservesQueryAndFiltersAndReranksWithoutHiding() {
        let app = launch()
        openPicker(app)
        waitForGym(app, "Studio Nord")
        searchField(app).tap()
        searchField(app).typeText("Bank")
        let bench = waitForRow(app, "barbell-bench-press-medium-grip")
        XCTAssertFalse(bench.label.contains("Gerät nicht in"))
        selectOption(app, menu: "exercise.filter.muscle", option: "Brust")
        _ = waitForRow(app, "incline-dumbbell-press")

        switchGym(app, to: "Keller")
        waitForGym(app, "Keller")
        XCTAssertEqual(searchField(app).value as? String, "Bank")
        let benchInKeller = waitForRow(app, "barbell-bench-press-medium-grip")
        waitForLabel(benchInKeller, contains: "Gerät nicht in Keller")
        let inclineInKeller = waitForRow(app, "incline-dumbbell-press")
        XCTAssertFalse(inclineInKeller.label.contains("Gerät nicht in Keller"))
        XCTAssertTrue(app.buttons["exercise.filter.clear"].exists)
        shot(app, "gym-switch-hint")

        switchGym(app, to: "Studio Nord")
        waitForGym(app, "Studio Nord")
        XCTAssertEqual(searchField(app).value as? String, "Bank")
        let benchBack = waitForRow(app, "barbell-bench-press-medium-grip")
        waitForLabelNotContains(benchBack, "Gerät nicht in")
        XCTAssertTrue(app.buttons["exercise.filter.clear"].exists)
    }

    func testGymSwitchFailureKeepsPreviousGymQueryAndFilter() {
        let app = launch(failSwitch: true)
        openPicker(app)
        waitForGym(app, "Studio Nord")
        searchField(app).tap()
        searchField(app).typeText("Bank")
        _ = waitForRow(app, "barbell-bench-press-medium-grip")
        selectOption(app, menu: "exercise.filter.muscle", option: "Brust")

        switchGym(app, to: "Keller")
        let alert = app.alerts["Fehler"].firstMatch
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        XCTAssertTrue(alert.staticTexts["Fehler auf dem Server. Bitte erneut versuchen."].exists)
        alert.buttons["OK"].tap()

        waitForGym(app, "Studio Nord")
        XCTAssertEqual(searchField(app).value as? String, "Bank")
        let bench = waitForRow(app, "barbell-bench-press-medium-grip")
        XCTAssertFalse(bench.label.contains("Gerät nicht in Studio Nord"))
        XCTAssertTrue(app.buttons["exercise.filter.clear"].exists)
    }

    func testNoPreferenceAndNoGymKeepSearchUsable() {
        let app = launch()
        openPicker(app)
        waitForGym(app, "Studio Nord")
        switchGym(app, to: "Keine Präferenz")
        waitForGym(app, "Keine Präferenz")
        searchField(app).tap()
        searchField(app).typeText("Bank")
        let bench = waitForRow(app, "barbell-bench-press-medium-grip")
        XCTAssertFalse(bench.label.contains("Gerät nicht in"))
        shot(app, "no-preference")
        closeSheet(app)
        app.terminate()

        let noGym = launch(gyms: false)
        openPicker(noGym)
        XCTAssertFalse(noGym.buttons["gym.switcher"].exists)
        searchField(noGym).tap()
        searchField(noGym).typeText("Rudern")
        let row = waitForRow(noGym, "bent-over-barbell-row")
        XCTAssertFalse(row.label.contains("Gerät nicht in"))
        clearSearch(noGym)
        noGym.buttons["exercise.filter.home"].tap()
        _ = waitForRow(noGym, "push-up")
    }

    func testSwapSheetFiltersGymSwitchHintAndSwap() {
        let app = launch()
        openSwap(app)
        waitForGym(app, "Studio Nord")
        let suggestion = app.buttons["swap-exercise-incline-dumbbell-press"].firstMatch
        XCTAssertTrue(suggestion.waitForExistence(timeout: 5))
        waitForLabel(suggestion, contains: "Gerät nicht in Studio Nord")

        searchField(app).tap()
        searchField(app).typeText("Rudern")
        let row = app.buttons["swap-exercise-bent-over-barbell-row"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        XCTAssertFalse(row.label.contains("Gerät nicht in Studio Nord"))

        // Filters work in exchange search and an incompatible combination shows the empty state.
        selectOption(app, menu: "exercise.filter.muscle", option: "Rumpf")
        XCTAssertTrue(app.staticTexts["Keine Übung gefunden"].waitForExistence(timeout: 5))
        app.buttons["Filter zurücksetzen"].firstMatch.tap()
        XCTAssertTrue(row.waitForExistence(timeout: 5))

        // Changing gym while searching keeps the query and still shows the now unavailable row.
        switchGym(app, to: "Keller")
        waitForGym(app, "Keller")
        XCTAssertEqual(searchField(app).value as? String, "Rudern")
        let rowInKeller = app.buttons["swap-exercise-bent-over-barbell-row"].firstMatch
        XCTAssertTrue(rowInKeller.waitForExistence(timeout: 5))
        waitForLabel(rowInKeller, contains: "Gerät nicht in Keller")

        // Clearing the query shows refreshed suggestions; the dumbbell press is available in Keller.
        clearSearch(app)
        let refreshed = app.buttons["swap-exercise-incline-dumbbell-press"].firstMatch
        XCTAssertTrue(refreshed.waitForExistence(timeout: 5))
        waitForLabelNotContains(refreshed, "Gerät nicht in")
        // Home shortcut filters suggestions too and can be cleared to bring them back.
        app.buttons["exercise.filter.home"].tap()
        XCTAssertTrue(app.staticTexts["Keine ähnliche Übung"].waitForExistence(timeout: 5))
        app.buttons["Filter zurücksetzen"].firstMatch.tap()
        XCTAssertTrue(refreshed.waitForExistence(timeout: 5))
        shot(app, "swap-filters")

        refreshed.tap()
        XCTAssertTrue(app.staticTexts["Schrägbankdrücken"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Optionen für Schrägbankdrücken"].firstMatch.exists)
    }

    func testOldCatalogDisablesHomeAndOffersRefreshHint() {
        let app = launch(oldCatalog: true)
        openPicker(app)
        let hint = app.buttons["exercise.filter.refresh"].firstMatch
        XCTAssertTrue(hint.waitForExistence(timeout: 5))
        let home = app.buttons["exercise.filter.home"]
        XCTAssertTrue(home.exists)
        XCTAssertFalse(home.isEnabled)
        searchField(app).tap()
        searchField(app).typeText("Rudern")
        _ = waitForRow(app, "bent-over-barbell-row")
        hint.tap()
        XCTAssertTrue(home.waitForExistence(timeout: 5))
        XCTAssertFalse(home.isEnabled)
    }

    func testScreenshots() {
        let app = launch()
        openPicker(app)
        waitForGym(app, "Studio Nord")
        shot(app, "picker-gym")
        selectOption(app, menu: "exercise.filter.equipment", option: "Ohne Geräte")
        selectOption(app, menu: "exercise.filter.muscle", option: "Brust")
        _ = waitForRow(app, "push-up")
        shot(app, "picker-combined")
        app.buttons["exercise.filter.clear"].tap()
        searchField(app).tap()
        searchField(app).typeText("Bank")
        switchGym(app, to: "Keller")
        waitForGym(app, "Keller")
        let bench = waitForRow(app, "barbell-bench-press-medium-grip")
        waitForLabel(bench, contains: "Gerät nicht in Keller")
        shot(app, "picker-hint")
        closeSheet(app)
        openSwap(app)
        XCTAssertTrue(app.buttons["swap-exercise-incline-dumbbell-press"].firstMatch.waitForExistence(timeout: 5))
        shot(app, "swap")
    }
}