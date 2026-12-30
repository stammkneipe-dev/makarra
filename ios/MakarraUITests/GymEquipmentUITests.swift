import XCTest

@MainActor
final class GymEquipmentUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testSavingEquipmentShowsItOnTheStudio() {
        let app = launch(seeded: false)
        tap(app, "gym.add")
        let name = app.textFields["gym.name"]
        XCTAssertTrue(name.waitForExistence(timeout: 5))
        name.tap()
        name.typeText("Keller\n")
        tap(app, "gym.equipment")
        let search = app.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        search.tap()
        search.typeText("Kurz")
        tap(app, "gym.equipment.dumbbells")
        XCTAssertFalse(app.buttons["gym.equipment.barbell"].exists)
        let equipment = app.navigationBars["Ausstattung"]
        equipment.buttons["Schließen"].tap()
        let back = equipment.buttons["BackButton"]
        XCTAssertTrue(back.waitForExistence(timeout: 5))
        back.tap()
        tap(app, "gym.save")
        XCTAssertTrue(app.buttons["gym.weights"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["gym.equipment"].label.contains("Kurzhanteln"))
        XCTAssertTrue(app.buttons["gym.menu.g-demo-1"].label.contains("Keller"))
    }

    func testEquipmentScreensLight() {
        let app = launch()
        shot(app, "01-studio")
        switchToKeller(app)
        tap(app, "gym.equipment")
        XCTAssertTrue(app.buttons["gym.equipment.dumbbells"].waitForExistence(timeout: 5))
        shot(app, "02-equipment")
        tap(app, "Abbrechen")
        tap(app, "gym.weights")
        XCTAssertTrue(app.buttons["gym.accept.dumbbells"].waitForExistence(timeout: 5))
        shot(app, "03-weights")
        tap(app, "gym.weights.dumbbells.base")
        let apply = app.buttons["gym.apply"]
        XCTAssertTrue(apply.waitForExistence(timeout: 5))
        shot(app, "04-ranges")
        let step = app.textFields["Schritt"].firstMatch
        step.tap()
        step.typeText("999")
        XCTAssertFalse(apply.isEnabled)
        shot(app, "05-validation")
    }

    func testEquipmentScreensDark() {
        let app = launch(style: "Dark")
        switchToKeller(app)
        tap(app, "gym.weights")
        tap(app, "gym.accept.dumbbells")
        tap(app, "gym.save")
        tap(app, "gym.weights")
        XCTAssertTrue(app.staticTexts["Gespeichert"].waitForExistence(timeout: 5))
        shot(app, "06-saved-dark")
        tap(app, "Abbrechen")
        tap(app, "gym.exercises")
        let search = app.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        search.tap()
        search.typeText("Bank\n")
        shot(app, "07-exercises-dark")
    }

    func testRemovingAnExerciseOverrideLeavesTheSuggestion() {
        let app = launch()
        switchToKeller(app)
        tap(app, "gym.weights")
        tap(app, "gym.override.dumbbells")
        tap(app, "exercise-row-barbell-bench-press-medium-grip")
        tap(app, "gym.apply")
        tap(app, "gym.save")
        tap(app, "gym.weights")
        XCTAssertTrue(app.buttons["gym.weights.dumbbells.barbell-bench-press-medium-grip"].waitForExistence(timeout: 5))
        shot(app, "08-override")
        tap(app, "gym.removeOverride.dumbbells")
        tap(app, "gym.save")
        tap(app, "gym.weights")
        XCTAssertTrue(app.buttons["gym.accept.dumbbells"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["gym.removeOverride.dumbbells"].exists)
    }

    func testFailedSaveKeepsDraftForRetry() {
        let app = launch()
        tap(app, "gym.add")
        let name = app.textFields["gym.name"]
        XCTAssertTrue(name.waitForExistence(timeout: 5))
        name.tap()
        name.typeText("Keller")
        tap(app, "gym.save")
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 5))
        shot(app, "09-conflict")
        tap(app, "OK")
        XCTAssertEqual(name.value as? String, "Keller")
        name.tap()
        name.typeText(" West")
        tap(app, "gym.save")
        XCTAssertTrue(app.buttons["gym.activate.g-demo-3"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["gym.activate.g-demo-3"].label.contains("Keller West"))
    }

    func testRenameAndConfirmDelete() {
        let app = launch()
        tap(app, "gym.menu.g-keller")
        tap(app, "Umbenennen")
        let name = app.textFields["gym.name"]
        XCTAssertTrue(name.waitForExistence(timeout: 5))
        name.tap()
        name.typeText(" West")
        tap(app, "gym.save")
        let row = app.buttons["gym.activate.g-keller"]
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        XCTAssertTrue(row.label.contains("Keller West"))
        tap(app, "gym.menu.g-keller")
        tap(app, "Löschen")
        XCTAssertTrue(app.staticTexts["Studio löschen?"].waitForExistence(timeout: 5))
        shot(app, "10-delete")
        tap(app, "Löschen")
        XCTAssertTrue(row.waitForNonExistence(timeout: 5))
        tap(app, "gym.preference.none")
        XCTAssertTrue(app.buttons["gym.activate.g-nord"].waitForExistence(timeout: 5))
    }

    private func launch(style: String = "Light", seeded: Bool = true) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        if seeded { app.launchEnvironment["MAKARRA_DEMO_GYMS"] = "two" }
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-AppleInterfaceStyle", style]
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Heute"].waitForExistence(timeout: 10))
        navOpenProfilePage(app, "Studios und Ausrüstung")
        tap(app, "settings.studio")
        XCTAssertTrue(app.buttons["gym.add"].waitForExistence(timeout: 5))
        return app
    }

    private func switchToKeller(_ app: XCUIApplication) {
        tap(app, "gym.activate.g-keller")
        XCTAssertTrue(app.buttons["gym.activate.g-nord"].waitForExistence(timeout: 5))
    }

    private func tap(_ app: XCUIApplication, _ id: String, file: StaticString = #filePath, line: UInt = #line) {
        let button = app.buttons[id].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 5), "Missing \(id)", file: file, line: line)
        for _ in 0..<5 where !button.isHittable { app.swipeUp() }
        button.tap()
    }

    private func shot(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(data: app.screenshot().pngRepresentation, uniformTypeIdentifier: "public.png")
        attachment.name = "review-\(name).png"
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}