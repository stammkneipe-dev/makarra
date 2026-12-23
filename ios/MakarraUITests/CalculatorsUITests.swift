import XCTest

/// Issue #290: the calculator card in the Kraft tab, launched offline through `MAKARRA_DEMO`.
@MainActor
final class CalculatorsUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    private func openCalculator(accessibilitySize: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "empty"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE"]
        if accessibilitySize {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        }
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Heute"].waitForExistence(timeout: 10))
        navOpenProgress(app, "Übersicht")

        let header = app.staticTexts["Rechner"]
        let open = app.buttons["calculator.open"]
        for _ in 0..<24 {
            if open.exists && open.isHittable { break }
            app.swipeUp()
        }
        XCTAssertTrue(header.waitForExistence(timeout: 5), "Rechner section missing")
        open.tap()
        XCTAssertTrue(app.buttons["calculator.done"].waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertTrue(app.navigationBars.staticTexts["Rechner"].exists)
        return app
    }

    func testCalculatorCardShowsWilksDotsAndBmi() throws {
        let app = openCalculator()
        XCTAssertTrue(result(app, "Gewicht und Leistung für Wilks und DOTS eingeben.").exists)

        type(app, label: "Gewicht", "80")
        type(app, label: "Leistung", "100")
        XCTAssertTrue(result(app, "Wilks · 1994, 68,3 Punkte").waitForExistence(timeout: 5))
        XCTAssertTrue(result(app, "DOTS · 2019, 69,0 Punkte").exists)
        type(app, label: "Größe", "180")
        XCTAssertTrue(result(app, "BMI, 24,7, CDC-Kategorien ab 20 Jahren").exists)
        type(app, label: "Alter", "30")
        app.buttons["calculator.done"].tap()

        // The shared vectors' male-average case, shown with one decimal in de_DE.
        XCTAssertTrue(result(app, "BMI, 24,7, Normalgewicht · CDC").waitForExistence(timeout: 5))
        XCTAssertTrue(result(app, "Körperfett, 20,3 %, Schätzung nach Deurenberg").exists)
        XCTAssertTrue(result(app, "FFMI, 19,7, Fettfreie Masse pro m²").exists)
        XCTAssertTrue(result(app, "Auf 1,80 m normiert, 19,7, FFMI").exists)
        XCTAssertTrue(result(app, "Wilks · 1994, 68,3 Punkte").exists)
        XCTAssertTrue(result(app, "DOTS · 2019, 69,0 Punkte").exists)
        try audit(app)
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = "calculators"
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    func testCalculatorAtLargestTextSize() throws {
        let app = openCalculator(accessibilitySize: true)
        try audit(app)
        type(app, label: "Gewicht", "100")
        type(app, label: "Größe", "200")
        type(app, label: "Alter", "19")
        app.buttons["calculator.done"].tap()
        let bmi = result(app, "BMI, 25,0, CDC-Kategorien ab 20 Jahren")
        for _ in 0..<10 where !bmi.isHittable {
            app.swipeUp()
        }
        XCTAssertTrue(bmi.isHittable)
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "calculators-ax"
        shot.lifetime = .keepAlways
        add(shot)
        // Audit the filled sheet at rest, not mid-scroll: rows clipped under the glass navigation bar
        // fail contrast against the blur at whatever offset the swipes stop (as in
        // AccessibilityAuditTests, "Über & Diagnose"). The default-size test audits every result.
        let weight = app.textFields["Gewicht"]
        for _ in 0..<10 where !weight.isHittable {
            app.swipeDown()
        }
        XCTAssertTrue(weight.isHittable)
        // The glass navigation bar blurs rows still scrolling underneath it. Wait for the
        // deceleration to settle before auditing at rest; otherwise the audit samples a transient
        // contrast failure with no element.
        var frame = weight.frame
        var stable = 0
        for _ in 0..<20 {
            usleep(200_000)
            let next = weight.frame
            if next == frame {
                stable += 1
                if stable >= 3 { break }
            } else {
                stable = 0
            }
            frame = next
        }
        usleep(400_000)
        try audit(app)
    }

    func testInvalidLiftLeavesBodyValuesVisible() {
        let app = openCalculator()
        type(app, label: "Gewicht", "100")
        type(app, label: "Größe", "200")
        type(app, label: "Alter", "20")
        type(app, label: "Leistung", "601")
        XCTAssertTrue(result(app, "1–600").waitForExistence(timeout: 5))
        XCTAssertTrue(result(app, "BMI, 25,0, Übergewicht · CDC").exists)
        XCTAssertFalse(app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'Wilks ·'")).firstMatch.exists)
    }

    /// Fails on every audit issue with the element's label and frame, so a failure names its cause.
    private func audit(_ app: XCUIApplication) throws {
        try app.performAccessibilityAudit { issue in
            let element = issue.element.map { "\($0.label) \($0.frame)" } ?? "no element"
            XCTFail("a11y-audit \(issue.compactDescription) at \(element)")
            return true
        }
    }

    /// Each result is one combined accessibility element that reads value, meaning and category.
    private func result(_ app: XCUIApplication, _ sentence: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", sentence)).firstMatch
    }

    private func type(_ app: XCUIApplication, label: String, _ text: String) {
        let field = app.textFields[label]
        for _ in 0..<4 where !field.isHittable {
            app.swipeUp()
        }
        XCTAssertTrue(field.waitForExistence(timeout: 5), "\(label) field missing")
        field.tap()
        field.typeText(text)
    }
}
