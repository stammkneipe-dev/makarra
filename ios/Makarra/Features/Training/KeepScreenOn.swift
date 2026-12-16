import SwiftUI
import UIKit

/// "Bildschirm im Training an lassen" in Einstellungen → Training (#373). Stored on this device,
/// never synced to the server; the live workout's options menu writes the same key.
enum KeepScreenOnPreference {
    static let key = "keepScreenOnDuringWorkout"
    static let defaultOn = false

    static func isOn(in defaults: UserDefaults = .standard) -> Bool {
        defaults.object(forKey: key) as? Bool ?? defaultOn
    }
}

/// Whether the idle timer may be switched off (#373): only with the setting on, a workout
/// actually running, the app active in the foreground and the live workout screen on screen.
/// A workout in another tab keeps the screen free to sleep, so a forgotten workout cannot hold
/// the phone awake while the user reads something else.
enum KeepScreenOnPolicy {
    static func staysOn(settingOn: Bool, workoutRunning: Bool, appActive: Bool, liveScreenVisible: Bool) -> Bool {
        settingOn && workoutRunning && appActive && liveScreenVisible
    }
}

/// The one call `UIApplication.isIdleTimerDisabled` goes through, so tests can watch it.
@MainActor
protocol IdleTimerSettings: AnyObject {
    var isIdleTimerDisabled: Bool { get set }
}

extension UIApplication: IdleTimerSettings {}

/// The single owner of `isIdleTimerDisabled` (#373). Every input change recomputes the whole
/// state from `KeepScreenOnPolicy`, so one missed "off" cannot leave the screen awake. All
/// inputs start false: nothing keeps the screen on before the live workout says so.
@MainActor
final class KeepScreenOnController {
    static let shared = KeepScreenOnController(timer: UIApplication.shared)

    struct Inputs: Equatable {
        var settingOn = false
        var workoutRunning = false
        var appActive = false
        var liveScreenVisible = false

        var staysOn: Bool {
            KeepScreenOnPolicy.staysOn(
                settingOn: settingOn,
                workoutRunning: workoutRunning,
                appActive: appActive,
                liveScreenVisible: liveScreenVisible
            )
        }
    }

    private let timer: any IdleTimerSettings
    private(set) var inputs = Inputs()

    init(timer: any IdleTimerSettings) {
        self.timer = timer
    }

    /// Replaces the given inputs and applies the result; omitted inputs keep their value.
    func update(settingOn: Bool? = nil, workoutRunning: Bool? = nil, appActive: Bool? = nil, liveScreenVisible: Bool? = nil) {
        if let settingOn { inputs.settingOn = settingOn }
        if let workoutRunning { inputs.workoutRunning = workoutRunning }
        if let appActive { inputs.appActive = appActive }
        if let liveScreenVisible { inputs.liveScreenVisible = liveScreenVisible }
        timer.isIdleTimerDisabled = inputs.staysOn
    }

    /// Every input back to false, for when the driven screen goes away.
    func reset() {
        inputs = Inputs()
        timer.isIdleTimerDisabled = false
    }

    // Dropping the controller must not leave the screen awake either; the shared one lives for
    // the whole app, so this is the safety net for a screen-scoped instance.
    isolated deinit {
        timer.isIdleTimerDisabled = false
    }
}

/// Drives `KeepScreenOnController` from the live workout's presence, the selected tab, the
/// setting and the scene phase. Attached where the tab selection is known (`MainTabs`).
struct KeepScreenOnDuringWorkout: ViewModifier {
    let workoutRunning: Bool
    let liveScreenVisible: Bool
    @AppStorage(KeepScreenOnPreference.key) private var settingOn = KeepScreenOnPreference.defaultOn
    @Environment(\.scenePhase) private var scenePhase
    @State private var onScreen = false

    func body(content: Content) -> some View {
        content
            .onAppear {
                onScreen = true
                sync()
            }
            .onDisappear {
                onScreen = false
                sync()
            }
            .onChange(of: workoutRunning, initial: true) { _, _ in sync() }
            .onChange(of: liveScreenVisible) { _, _ in sync() }
            .onChange(of: settingOn) { _, _ in sync() }
            .onChange(of: scenePhase) { _, _ in sync() }
    }

    private func sync() {
        KeepScreenOnController.shared.update(
            settingOn: settingOn,
            workoutRunning: workoutRunning,
            appActive: scenePhase == .active,
            liveScreenVisible: onScreen && liveScreenVisible
        )
    }
}
