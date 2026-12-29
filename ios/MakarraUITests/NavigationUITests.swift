import XCTest

/// The four tabs, the profile corner and the two spontaneous starts after the navigation rework.
@MainActor
final class NavigationUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testFourTabsAndProfileReachEveryArea() {
        let app = launch(demo: "planned")
        for tab in ["Heute", "Plan", "Coach", "Fortschritt"] {
            XCTAssertTrue(app.tabBars.buttons[tab].waitForExistence(timeout: 10), "tab \(tab) missing")
        }

        app.tabBars.buttons["Plan"].tap()
        XCTAssertTrue(app.navigationBars["Plan"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["Diese Woche"].waitForExistence(timeout: 10), "plan week missing")

        app.tabBars.buttons["Coach"].tap()
        XCTAssertTrue(app.textFields.firstMatch.waitForExistence(timeout: 10), "coach composer missing")

        app.tabBars.buttons["Fortschritt"].tap()
        XCTAssertTrue(app.segmentedControls.buttons["Übersicht"].waitForExistence(timeout: 10), "progress picker missing")

        app.buttons["open-profile"].tap()
        XCTAssertTrue(app.navigationBars["Profil"].waitForExistence(timeout: 10), "profile sheet missing")
        app.descendants(matching: .any)["profile.settings"].tap()
        XCTAssertTrue(app.navigationBars["Einstellungen"].waitForExistence(timeout: 10), "settings page missing")
    }

    func testTodayAtLargestTextSizeCanStartImmediately() {
        let app = launch(demo: "planned", size: "UICTContentSizeCategoryAccessibilityXXXL")
        let start = app.buttons["Training starten"]
        visible(start)
        XCTAssertLessThanOrEqual(start.frame.maxY, app.tabBars.firstMatch.frame.minY)
        start.tap()
        visible(app.buttons["Trainingsoptionen"])
    }

    func testHistoryFilterOpensOnlyMatchingWorkouts() {
        let app = launch(demo: "planned")
        navOpenProgress(app, "Verlauf")
        let entries = app.buttons.matching(identifier: "history.workout")
        XCTAssertTrue(entries.element(boundBy: 2).waitForExistence(timeout: 5))
        app.buttons["Filter"].tap()
        app.buttons["Kraft"].tap()
        XCTAssertTrue(entries.element(boundBy: 1).waitForNonExistence(timeout: 5))
        let bench = entries.matching(NSPredicate(format: "label CONTAINS 'Bankdrücken'")).firstMatch
        visible(bench)
        bench.tap()
        XCTAssertTrue(app.staticTexts["Bankdrücken"].waitForExistence(timeout: 5))
    }

    func testEmptyTodaySendsPlanningToPlan() {
        let app = launch(demo: "empty")
        let plan = app.buttons["Training planen"]
        XCTAssertTrue(plan.waitForExistence(timeout: 10), "planning entry missing")
        plan.tap()
        XCTAssertTrue(app.navigationBars["Plan"].waitForExistence(timeout: 10), "did not switch to Plan")
    }

    func testSpontaneousTilesStartFreeAndOpenTheMuscleBuilder() {
        let app = launch(demo: "empty")
        let free = app.buttons["start-free"]
        XCTAssertTrue(free.waitForExistence(timeout: 10), "free tile missing")
        free.tap()
        XCTAssertTrue(app.buttons["Trainingsoptionen"].waitForExistence(timeout: 10), "free workout did not start")
        app.terminate()

        let second = launch(demo: "empty")
        let muscles = second.buttons["open-muscle-builder"]
        XCTAssertTrue(muscles.waitForExistence(timeout: 10), "muscle tile missing")
        muscles.tap()
        XCTAssertTrue(
            second.staticTexts["Tippe auf Muskeln oder Namen."].waitForExistence(timeout: 10),
            "session builder did not open"
        )
    }

    func testChooseProgram() {
        let app = launch(demo: "programs")
        navOpenTab(app, "Plan")
        app.buttons["Trainingsplan wählen"].tap()
        capture(app, "programs")
        XCTAssertFalse(app.navigationBars["Training planen"].exists)
        XCTAssertFalse(app.textFields["Titel"].exists)
        visible(app.buttons["Plan finden"])
        back(app, "Trainingspläne")
        visible(app.buttons["Routine anlegen"])
    }

    func testNewRoutine() {
        let app = launch(demo: "programs")
        navOpenTab(app, "Plan")
        app.buttons["Routine anlegen"].tap()
        capture(app, "routine")
        XCTAssertTrue(app.navigationBars["Routine anlegen"].waitForExistence(timeout: 3))
        XCTAssertFalse(app.navigationBars["Training planen"].exists)
        visible(app.buttons["Übung hinzufügen"])
        XCTAssertTrue(app.segmentedControls.buttons["Jede Woche"].isSelected)
        XCTAssertFalse(app.datePickers.firstMatch.exists)
        let progressive = app.switches["Gewichte mitwachsen lassen"].firstMatch
        reveal(app, progressive)
        let monday = app.buttons["weekday-1"]
        XCTAssertFalse(monday.isSelected)
        monday.tap()
        XCTAssertTrue(monday.isSelected)
        app.buttons["Abbrechen"].tap()
        visible(app.buttons["Trainingsplan wählen"])
        XCTAssertFalse(app.navigationBars["Trainingspläne"].exists)
    }

    func testProfileEditor() {
        let app = openProfilePage("Profil und Ziel bearbeiten")
        visible(app.textFields["Anzeigename"])
        visible(app.buttons["Speichern"])
        XCTAssertFalse(app.buttons["settings.studio"].exists)
        app.buttons["Speichern"].tap()
        visible(app.buttons["Gespeichert"])
        closeProfile(app, "Profil und Ziel bearbeiten")
    }

    func testEquipment() {
        let app = openProfilePage("Studios und Ausrüstung")
        let studio = app.buttons["settings.studio"]
        visible(studio)
        XCTAssertFalse(app.textFields["Anzeigename"].exists)
        studio.tap()
        visible(app.buttons["gym.add"])
        app.navigationBars.buttons.firstMatch.tap()
        closeProfile(app, "Studios und Ausrüstung")
    }

    func testGeneralSettings() {
        let app = openProfilePage("Einstellungen")
        visible(app.buttons["KI-Coach"])
        XCTAssertFalse(app.textFields["Anzeigename"].exists)
        XCTAssertFalse(app.buttons["settings.studio"].exists)
        closeProfile(app, "Einstellungen")
    }

    private func openProfilePage(_ title: String) -> XCUIApplication {
        let app = launch(demo: "empty")
        navOpenProfilePage(app, title == "Einstellungen" ? "profile.settings" : title)
        capture(app, title)
        XCTAssertTrue(app.navigationBars[title].waitForExistence(timeout: 3))
        if title != "Einstellungen" {
            XCTAssertFalse(app.navigationBars["Einstellungen"].exists)
            XCTAssertFalse(app.buttons["KI-Coach"].exists)
        }
        return app
    }

    private func closeProfile(_ app: XCUIApplication, _ title: String) {
        back(app, title)
        app.navigationBars["Profil"].buttons["Schließen"].tap()
        visible(app.tabBars.buttons["Plan"])
        XCTAssertFalse(app.navigationBars["Profil"].exists)
    }

    func testEnduranceOnlyDayOffersTrainingPlanen() {
        let app = launch(demo: "planned")
        navOpenTab(app, "Plan")
        let chip = app.buttons.matching(NSPredicate(format: "label ENDSWITH '1 Einheit'")).firstMatch
        XCTAssertTrue(chip.waitForExistence(timeout: 10), "endurance-only day chip missing")
        reveal(app, chip)
        chip.tap()
        let action = app.buttons["Training planen"]
        reveal(app, action)
        XCTAssertEqual(app.buttons.matching(identifier: "Training planen").count, 1)
    }

    func testEmptyDay() { checkEmptyDay(large: false) }
    func testEmptyDayLargeText() { checkEmptyDay(large: true) }

    private func checkEmptyDay(large: Bool) {
        let app = launch(demo: "empty", size: large ? "UICTContentSizeCategoryAccessibilityXL" : nil)
        navOpenTab(app, "Plan")
        let next = app.buttons["Nächste Woche"]
        reveal(app, next)
        next.tap()
        let days = app.buttons.matching(NSPredicate(format: "label ENDSWITH '0 Einheiten'"))
        let day = days.element(boundBy: 1)
        reveal(app, day)
        let date = String(day.label.dropLast(", 0 Einheiten".count))
        day.tap()
        XCTAssertTrue(day.isSelected)
        let action = app.buttons["Training planen"]
        reveal(app, action)
        capture(app, large ? "empty-large" : "empty")
        XCTAssertEqual(app.buttons.matching(identifier: "Training planen").count, 1)
        XCTAssertGreaterThan(action.frame.width, action.frame.height * 2)
        if !large { XCTAssertLessThan(action.frame.height, 60) }
        action.tap()
        XCTAssertTrue(app.navigationBars["Training planen"].waitForExistence(timeout: 3))
        XCTAssertFalse(app.navigationBars["Trainingspläne"].exists)
        XCTAssertFalse(app.navigationBars["Routine anlegen"].exists)
        reveal(app, app.datePickers.firstMatch)
        XCTAssertTrue(app.segmentedControls.buttons["Datum"].isSelected)
        XCTAssertTrue(app.staticTexts[date].exists, "Expected \(date)")
        capture(app, large ? "date-large" : "date")
        XCTAssertFalse(app.switches["Gewichte mitwachsen lassen"].exists)
        app.buttons["Abbrechen"].tap()
        visible(action)
        XCTAssertTrue(day.isSelected)
    }

    private func visible(_ element: XCUIElement) {
        XCTAssertTrue(element.wait(for: \.isHittable, toEqual: true, timeout: 4), "\(element)")
    }

    private func reveal(_ app: XCUIApplication, _ element: XCUIElement) {
        for _ in 0..<6 where !element.exists || !element.isHittable {
            app.swipeUp(velocity: .slow)
        }
        visible(element)
    }

    private func back(_ app: XCUIApplication, _ title: String) {
        let bar = app.navigationBars[title]
        bar.buttons.firstMatch.tap()
        XCTAssertTrue(bar.waitForNonExistence(timeout: 3))
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = name
        shot.lifetime = .keepAlways
        add(shot)
    }

    private func launch(demo: String, size: String? = nil) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = demo
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        if let size { app.launchArguments += ["-UIPreferredContentSizeCategoryName", size] }
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Heute"].waitForExistence(timeout: 10))
        return app
    }
}
