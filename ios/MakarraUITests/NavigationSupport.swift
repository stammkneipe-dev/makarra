import XCTest

/// Shared navigation for the UI tests after the four-tab rework. Old area names still work in
/// the tests, so each one reaches its new home: Heute, Fortschritt (with a page), or the profile's
/// Einstellungen.
@MainActor
func navOpen(_ app: XCUIApplication, _ title: String, file: StaticString = #filePath, line: UInt = #line) {
    switch title {
    case "Kraft":
        navOpenTab(app, "Heute", file: file, line: line)
    case "Tracking":
        navOpenProgress(app, "Körper", file: file, line: line)
    case "Verlauf":
        navOpenProgress(app, "Verlauf", file: file, line: line)
    case "Einstellungen":
        navOpenSettings(app, file: file, line: line)
    default:
        navOpenTab(app, title, file: file, line: line)
    }
}

@MainActor
func navOpenTab(_ app: XCUIApplication, _ title: String, file: StaticString = #filePath, line: UInt = #line) {
    let tab = app.tabBars.buttons[title]
    XCTAssertTrue(tab.waitForExistence(timeout: 10), "tab \(title) missing", file: file, line: line)
    tab.tap()
}

@MainActor
func navOpenProgress(_ app: XCUIApplication, _ section: String, file: StaticString = #filePath, line: UInt = #line) {
    navOpenTab(app, "Fortschritt", file: file, line: line)
    let segment = app.segmentedControls.buttons[section]
    XCTAssertTrue(segment.waitForExistence(timeout: 10), "progress section \(section) missing", file: file, line: line)
    segment.tap()
}

/// The profile is a sheet from the top-right corner now; Einstellungen is one of its pages.
@MainActor
func navOpenSettings(_ app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
    let profile = app.buttons["open-profile"]
    XCTAssertTrue(profile.waitForExistence(timeout: 10), "profile button missing", file: file, line: line)
    profile.tap()
    let settings = app.descendants(matching: .any)["profile.settings"]
    XCTAssertTrue(settings.waitForExistence(timeout: 10), "Einstellungen link missing", file: file, line: line)
    settings.tap()
}
