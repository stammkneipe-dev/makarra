import Foundation
import Testing
@testable import Makarra

/// Records what the app would do to the idle timer (#373).
@MainActor
private final class RecordingIdleTimer: IdleTimerSettings {
    var writes: [Bool] = []
    var isIdleTimerDisabled = false {
        didSet { writes.append(isIdleTimerDisabled) }
    }
}

@MainActor
@Suite("Keep screen on during a live workout (#373)")
struct KeepScreenOnTests {
    /// All sixteen combinations: only setting on, workout running, app active and the live
    /// screen visible together switch the idle timer off.
    @Test func staysOnOnlyWhenEveryConditionHolds() {
        for settingOn in [false, true] {
            for workoutRunning in [false, true] {
                for appActive in [false, true] {
                    for liveScreenVisible in [false, true] {
                        let expected = settingOn && workoutRunning && appActive && liveScreenVisible
                        let actual = KeepScreenOnPolicy.staysOn(
                            settingOn: settingOn,
                            workoutRunning: workoutRunning,
                            appActive: appActive,
                            liveScreenVisible: liveScreenVisible
                        )
                        #expect(actual == expected, "setting \(settingOn), running \(workoutRunning), active \(appActive), visible \(liveScreenVisible)")
                    }
                }
            }
        }
    }

    /// A running workout: leaving for another tab, backgrounding and switching the setting off
    /// each let the screen sleep again, and coming back re-arms it.
    @Test func everyTransitionFollowsThePolicy() {
        let timer = RecordingIdleTimer()
        let controller = KeepScreenOnController(timer: timer)
        controller.update(settingOn: true, workoutRunning: true, appActive: true, liveScreenVisible: true)
        #expect(timer.isIdleTimerDisabled)

        controller.update(liveScreenVisible: false)
        #expect(!timer.isIdleTimerDisabled)
        controller.update(liveScreenVisible: true)
        #expect(timer.isIdleTimerDisabled)

        controller.update(appActive: false)
        #expect(!timer.isIdleTimerDisabled)
        controller.update(appActive: true)
        #expect(timer.isIdleTimerDisabled)

        controller.update(settingOn: false)
        #expect(!timer.isIdleTimerDisabled)
        controller.update(settingOn: true)
        #expect(timer.isIdleTimerDisabled)

        controller.update(workoutRunning: false)
        #expect(!timer.isIdleTimerDisabled)
        // Finishing resets too, even if a stale view still says the workout runs.
        controller.update(workoutRunning: true)
        #expect(timer.isIdleTimerDisabled)
        controller.reset()
        #expect(!timer.isIdleTimerDisabled)
        #expect(controller.inputs == KeepScreenOnController.Inputs())
    }

    /// The setting is off until the user opts in, and lives only in this device's defaults.
    @Test func preferenceIsOffByDefault() throws {
        let name = "KeepScreenOnTests-" + UUID().uuidString
        let defaults = try #require(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        #expect(!KeepScreenOnPreference.isOn(in: defaults))
        defaults.set(true, forKey: KeepScreenOnPreference.key)
        #expect(KeepScreenOnPreference.isOn(in: defaults))
        defaults.set(false, forKey: KeepScreenOnPreference.key)
        #expect(!KeepScreenOnPreference.isOn(in: defaults))
    }

    @Test func droppingTheControllerLetsTheScreenSleep() {
        let timer = RecordingIdleTimer()
        var controller: KeepScreenOnController? = KeepScreenOnController(timer: timer)
        controller?.update(settingOn: true, workoutRunning: true, appActive: true, liveScreenVisible: true)
        #expect(timer.isIdleTimerDisabled)
        controller = nil
        #expect(!timer.isIdleTimerDisabled)
    }
}
