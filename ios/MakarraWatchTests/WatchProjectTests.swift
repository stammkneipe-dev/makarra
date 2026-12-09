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

    /// requestAccess shares workouts and reads heart rate plus active energy.
    @Test func healthTextsNameHeartRateEnergyAndTheWorkout() throws {
        let share = try #require(Bundle.main.object(forInfoDictionaryKey: "NSHealthShareUsageDescription") as? String)
        let update = try #require(Bundle.main.object(forInfoDictionaryKey: "NSHealthUpdateUsageDescription") as? String)
        #expect(share.contains("Puls"))
        #expect(share.contains("aktive Energie"))
        #expect(update.contains("Krafttraining"))
        #expect(update.contains("Puls"))
        #expect(update.contains("aktiver Energie"))
    }
}
