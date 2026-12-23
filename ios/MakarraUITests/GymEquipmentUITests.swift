import XCTest

/// ADR-038: the studio equipment screen in the demo, which saves without a Worker.
@MainActor
final class GymEquipmentUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testSavingEquipmentShowsItOnTheStudio() {
        let app = launch(style: "Light")
        openEditor(app)
        selectDumbbells(app)
        save(app)
        XCTAssertTrue(app.staticTexts["Keller"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Kurzhanteln"].waitForExistence(timeout: 5))
    }

    func testEquipmentScreensLight() {
        let app = launch(style: "Light")
        openEditor(app)
        selectDumbbells(app)
        dismissKeyboard(app)
        saveShot(app, name: "ios-gym-equipment-light")
        revealWeights(app)
        saveShot(app, name: "ios-gym-weights-light")
        openExercises(app)
        saveShot(app, name: "ios-gym-exercises-light")
    }

    func testEquipmentScreensDark() {
        let app = launch(style: "Dark")
        openEditor(app)
        selectDumbbells(app)
        dismissKeyboard(app)
        saveShot(app, name: "ios-gym-equipment-dark")
        revealWeights(app)
        saveShot(app, name: "ios-gym-weights-dark")
        openExercises(app)
        saveShot(app, name: "ios-gym-exercises-dark")
    }

    private func launch(style: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-AppleInterfaceStyle", style]
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Heute"].waitForExistence(timeout: 10))
        return app
    }

    private func openEditor(_ app: XCUIApplication) {
        navOpenProfilePage(app, "Studios und Ausrüstung")
        let studio = app.buttons["settings.studio"]
        for _ in 0..<8 where !studio.exists || !studio.isHittable {
            app.swipeUp()
        }
        XCTAssertTrue(studio.waitForExistence(timeout: 5), "Studio row missing")
        studio.tap()
        let add = app.buttons["gym.add"]
        XCTAssertTrue(add.waitForExistence(timeout: 5))
        add.tap()
        let name = app.textFields["gym.name"]
        XCTAssertTrue(name.waitForExistence(timeout: 5))
        name.tap()
        name.typeText("Keller")
    }

    private func selectDumbbells(_ app: XCUIApplication) {
        let row = app.buttons["gym.equipment.dumbbells"]
        for _ in 0..<6 where !row.exists || !row.isHittable {
            app.swipeUp()
        }
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        row.tap()
    }

    private func save(_ app: XCUIApplication) {
        let save = app.buttons["gym.save"]
        XCTAssertTrue(save.waitForExistence(timeout: 5))
        save.tap()
    }

    private func openExercises(_ app: XCUIApplication) {
        let link = app.buttons["gym.exercises"]
        for _ in 0..<16 where !link.exists || !link.isHittable {
            dragUp(app)
        }
        XCTAssertTrue(link.waitForExistence(timeout: 5))
        link.tap()
        let search = app.searchFields.firstMatch
        if search.waitForExistence(timeout: 3) {
            search.tap()
            search.typeText("Bank")
        }
    }

    /// The software keyboard covers the lower half of a physical phone and swallows
    /// `app.swipeUp()`; Return dismisses it, and dragging above it still scrolls if it stays.
    private func dismissKeyboard(_ app: XCUIApplication) {
        guard app.keyboards.firstMatch.exists else { return }
        let returnKey = app.keyboards.buttons["Return"]
        if returnKey.waitForExistence(timeout: 1) { returnKey.tap() }
        if app.keyboards.firstMatch.exists {
            app.staticTexts["Ausstattung"].tap()
        }
        _ = app.keyboards.firstMatch.waitForNonExistence(timeout: 2)
    }

    private func dragUp(_ app: XCUIApplication) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35))
        start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.1)))
    }

    /// The weight section sits under the long equipment list. Stop when a bound field is on screen.
    private func revealWeights(_ app: XCUIApplication) {
        let bound = app.textFields["Von"].firstMatch
        for _ in 0..<16 where !bound.isHittable {
            dragUp(app)
        }
    }

    private func saveShot(_ app: XCUIApplication, name: String) {
        let folder = URL(filePath: "/Users/henrysachs/Pictures/dp-screenshots", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try? app.screenshot().pngRepresentation.write(to: folder.appending(path: "\(name).png"))
    }
}
