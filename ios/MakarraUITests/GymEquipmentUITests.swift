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
        XCTAssertTrue(app.tabBars.buttons["Einstellungen"].waitForExistence(timeout: 10))
        return app
    }

    private func openEditor(_ app: XCUIApplication) {
        app.tabBars.buttons["Einstellungen"].tap()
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
        for _ in 0..<8 where !link.exists || !link.isHittable {
            app.swipeUp()
        }
        XCTAssertTrue(link.waitForExistence(timeout: 5))
        link.tap()
        let search = app.searchFields.firstMatch
        if search.waitForExistence(timeout: 3) {
            search.tap()
            search.typeText("Bank")
        }
    }

    private func dismissKeyboard(_ app: XCUIApplication) {
        if app.keyboards.firstMatch.exists {
            app.staticTexts["Ausstattung"].tap()
        }
    }

    /// The weight section sits under the long equipment list. Stop when a bound field is on screen.
    private func revealWeights(_ app: XCUIApplication) {
        let bound = app.textFields["Von"].firstMatch
        for _ in 0..<12 where !bound.isHittable {
            app.swipeUp()
        }
    }

    private func saveShot(_ app: XCUIApplication, name: String) {
        let folder = URL(filePath: "/Users/henrysachs/Pictures/dp-screenshots", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try? app.screenshot().pngRepresentation.write(to: folder.appending(path: "\(name).png"))
    }
}
