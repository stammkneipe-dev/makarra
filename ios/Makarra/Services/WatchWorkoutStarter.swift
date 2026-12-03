import Foundation
import HealthKit
import WatchConnectivity

/// Asks the watch to record the Health workout (ADR-014). True once the watch's session is
/// mirrored to this phone; false when no watch app can do it or it did not answer in time.
@MainActor
protocol WatchWorkoutStarter {
    /// A paired watch with Makarra installed. Says nothing about Health access on the watch; a
    /// watch without it never mirrors, and `start` times out.
    var isAvailable: Bool { get }
    func start() async -> Bool
}

/// `HKHealthStore.startWatchApp(with:)` wakes the watch app with the configuration, the watch
/// starts its primary session and mirrors it; `workoutSessionMirroringStartHandler` hands the
/// mirrored session to this phone. Apple: set the handler at launch, it may be called again after
/// a reconnect, each time with a new session.
@MainActor
final class SystemWatchStarter: WatchWorkoutStarter {
    static let shared = SystemWatchStarter()

    /// How long the phone waits for the mirrored session before it records itself.
    static let timeout: Duration = .seconds(8)

    private let store = HKHealthStore()
    /// The last mirrored session. Kept so it lives; the phone reads nothing from it yet.
    private var mirrored: HKWorkoutSession?
    private var waiting: CheckedContinuation<Bool, Never>?

    private init() {
        store.workoutSessionMirroringStartHandler = { session in
            Task { @MainActor in SystemWatchStarter.shared.arrived(session) }
        }
    }

    var isAvailable: Bool {
        guard HKHealthStore.isHealthDataAvailable(), WCSession.isSupported() else { return false }
        let session = WCSession.default
        return session.activationState == .activated && session.isPaired && session.isWatchAppInstalled
    }

    func start() async -> Bool {
        guard isAvailable, waiting == nil else { return false }
        let configuration = HKWorkoutConfiguration()
        configuration.activityType = .traditionalStrengthTraining
        configuration.locationType = .indoor
        let timeout = Task { [weak self] in
            try? await Task.sleep(for: Self.timeout)
            guard !Task.isCancelled else { return }
            self?.resolve(false)
        }
        defer { timeout.cancel() }
        return await withCheckedContinuation { continuation in
            waiting = continuation
            store.startWatchApp(with: configuration) { launched, _ in
                guard !launched else { return }
                Task { @MainActor in SystemWatchStarter.shared.resolve(false) }
            }
        }
    }

    private func arrived(_ session: HKWorkoutSession) {
        mirrored = session
        resolve(true)
    }

    private func resolve(_ started: Bool) {
        waiting?.resume(returning: started)
        waiting = nil
    }
}
