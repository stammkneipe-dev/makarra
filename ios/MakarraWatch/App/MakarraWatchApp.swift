import HealthKit
import SwiftUI
import WatchKit

@main
struct MakarraWatchApp: App {
    @WKApplicationDelegateAdaptor private var delegate: WatchAppDelegate
    @State private var model: WatchWorkoutModel

    init() {
        let channel = SystemWatchChannel.shared
        let model = WatchWorkoutModel(
            channel: channel, haptic: { WKInterfaceDevice.current().play(.notification) }, health: WatchAppDelegate.health
        )
        _model = State(initialValue: model)
        WatchAppDelegate.health.onRecordingStarted = { [weak model] workout in
            model?.recordingStarted(workout)
        }
        WatchAppDelegate.health.onEndingResult = { [weak model] workout, result in
            model?.endingResult(workout: workout, result: result)
        }
        channel.activate()
    }

    var body: some Scene {
        WindowGroup {
            WorkoutRoot(model: model)
                .task { await SystemWatchRecorder.shared.requestAccess() }
        }
    }
}

/// HealthKit wakes the app here: `startWatchApp` on the phone, or a session that outlived a crash.
final class WatchAppDelegate: NSObject, WKApplicationDelegate {
    @MainActor static let health = WatchHealth(recorder: SystemWatchRecorder.shared)

    func handle(_ workoutConfiguration: HKWorkoutConfiguration) {
        Task { @MainActor in Self.health.startRequested() }
    }

    func handleActiveWorkoutRecovery() {
        Task { @MainActor in Self.health.recover() }
    }
}
