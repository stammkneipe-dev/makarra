import HealthKit
import SwiftUI
import WatchKit

@main
struct MakarraWatchApp: App {
    @WKApplicationDelegateAdaptor private var delegate: WatchAppDelegate
    @State private var model: WatchWorkoutModel

    init() {
        let channel = SystemWatchChannel.shared
        _model = State(initialValue: WatchWorkoutModel(
            channel: channel, haptic: { WKInterfaceDevice.current().play(.notification) }, health: WatchAppDelegate.health
        ))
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
