import Foundation
import Testing
@testable import MakarraWatch

@Suite("Watch wiring: identifiers, companion")
struct WatchProjectTests {
    @Test func bundleIdentifierMatchesTheSingleSource() {
        #expect(Bundle.main.bundleIdentifier == AppIdentifiers.watchApp)
    }

    @Test func companionIsTheIPhoneApp() {
        #expect(Bundle.main.object(forInfoDictionaryKey: "WKCompanionAppBundleIdentifier") as? String == AppIdentifiers.app)
        #expect(Bundle.main.object(forInfoDictionaryKey: "WKRunsIndependentlyOfCompanionApp") as? Bool == false)
    }

    @Test func appNameIsMakarra() {
        #expect(Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String == "Makarra")
    }
}

@Suite("Watch wiring: Health")
struct WatchHealthWiringTests {
    @Test func backgroundModeIsWorkoutProcessingOnly() {
        #expect(Bundle.main.object(forInfoDictionaryKey: "WKBackgroundModes") as? [String] == ["workout-processing"])
    }

    @Test func healthTextsAreSet() {
        for key in ["NSHealthShareUsageDescription", "NSHealthUpdateUsageDescription"] {
            #expect((Bundle.main.object(forInfoDictionaryKey: key) as? String)?.isEmpty == false)
        }
    }
}
