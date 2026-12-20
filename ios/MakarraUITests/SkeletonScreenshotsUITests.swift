import XCTest

/// Captures the cold-load skeletons of Heute, Plan and Fortschritt with a delayed demo transport.
/// The attachments are exported from the xcresult into `$TMPDIR/opencode/skeleton-ios-*.png`.
@MainActor
final class SkeletonScreenshotsUITests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    func testTodaySkeleton() {
        let app = launch()
        openToday(app)
        shot(app, "today")
    }

    func testPlanSkeleton() {
        let app = launch()
        openTab(app, "Plan")
        shot(app, "plan")
    }

    func testProgressSkeleton() {
        let app = launch()
        openTab(app, "Fortschritt")
        shot(app, "progress")
    }

    func testTodaySkeletonDark() {
        let app = launch(style: "Dark")
        openToday(app)
        shot(app, "dark")
    }

    private func launch(style: String = "Light") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["MAKARRA_DEMO"] = "planned"
        // Longer than the 250 ms skeleton delay and short enough for the test timeout.
        app.launchEnvironment["MAKARRA_DEMO_DELAY_MS"] = "20000"
        app.launchArguments += ["-AppleLanguages", "(de)", "-AppleLocale", "de_DE", "-AppleInterfaceStyle", style]
        app.launch()
        return app
    }

    private func openToday(_ app: XCUIApplication) {
        XCTAssertTrue(app.tabBars.buttons["Heute"].waitForExistence(timeout: 30))
        waitForSkeleton(app)
    }

    private func openTab(_ app: XCUIApplication, _ title: String) {
        XCTAssertTrue(app.tabBars.buttons[title].waitForExistence(timeout: 30))
        app.tabBars.buttons[title].tap()
        waitForSkeleton(app)
    }

    private func waitForSkeleton(_ app: XCUIApplication) {
        let skeleton = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier == %@", "loading-skeleton"))
            .firstMatch
        // A settle second: the skeleton appears 250 ms after the load starts. Then poll the
        // snapshot, because the delayed demo keeps it on screen for seconds.
        Thread.sleep(forTimeInterval: 1)
        let deadline = Date().addingTimeInterval(25)
        while Date() < deadline {
            if skeleton.exists { return }
            Thread.sleep(forTimeInterval: 0.5)
        }
        XCTFail("loading skeleton did not appear")
    }

    private func shot(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
