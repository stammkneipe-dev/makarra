import Foundation
import HealthKit
import WatchConnectivity

/// Asks the watch to record the Health workout (ADR-014). True once the watch's session is
/// mirrored to this phone and the watch acknowledged the exact draft; false when no watch app can
/// do it or it did not answer in time.
@MainActor
protocol WatchWorkoutStarter {
    /// A paired watch with Makarra installed. Says nothing about Health access on the watch; a
    /// watch without it never mirrors, and `start` times out.
    var isAvailable: Bool { get }
    func start() async -> Bool
    /// Starts recording for one draft; only a matching `acknowledge(workout:)` resolves true (#24).
    func start(workout: String) async -> Bool
    /// The watch bound its Health session to this draft.
    func acknowledge(workout: String)
}

extension WatchWorkoutStarter {
    /// Older fakes and call sites that have no draft id keep their old behavior.
    func start(workout: String) async -> Bool { await start() }
    func acknowledge(workout: String) {}
}

/// `HKHealthStore.startWatchApp(with:)` wakes the watch app with the configuration, the watch
/// starts its primary session and mirrors it; `workoutSessionMirroringStartHandler` hands the
/// mirrored session to this phone. Apple: set the handler at launch, it may be called again after
/// a reconnect, each time with a new session.
@MainActor
final class SystemWatchStarter: WatchWorkoutStarter {
    static let shared = SystemWatchStarter()

    /// How long the phone waits for the watch's draft-specific acknowledgment before it records
    /// itself.
    static let timeout: Duration = .seconds(8)

    private struct Attempt {
        let id: UUID
        let workout: String
        let continuation: CheckedContinuation<Bool, Never>
    }

    private let store = HKHealthStore()
    /// The last mirrored session. Kept so it lives; the phone reads nothing from it yet.
    private var mirrored: HKWorkoutSession?
    private var attempt: Attempt?
    private var deadline: Task<Void, Never>?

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
        await start(workout: "")
    }

    func start(workout: String) async -> Bool {
        guard isAvailable, attempt == nil else { return false }
        let id = UUID()
        return await withCheckedContinuation { continuation in
            attempt = Attempt(id: id, workout: workout, continuation: continuation)
            deadline?.cancel()
            deadline = Task { [weak self] in
                try? await Task.sleep(for: Self.timeout)
                guard !Task.isCancelled, let self else { return }
                self.resolve(false, attempt: id)
            }
            let configuration = HKWorkoutConfiguration()
            configuration.activityType = .traditionalStrengthTraining
            configuration.locationType = .indoor
            store.startWatchApp(with: configuration) { [weak self] launched, _ in
                guard !launched else { return }
                Task { @MainActor in self?.resolve(false, attempt: id) }
            }
        }
    }

    /// The watch bound its running session to `workout`; the waiting attempt with that exact id
    /// succeeds. A late mirror or callback from an older attempt cannot resolve the next one.
    func acknowledge(workout: String) {
        guard let attempt, attempt.workout.isEmpty || attempt.workout == workout else { return }
        resolve(true, attempt: attempt.id)
    }

    private func arrived(_ session: HKWorkoutSession) {
        mirrored = session
    }

    private func resolve(_ started: Bool, attempt id: UUID) {
        guard let current = attempt, current.id == id else { return }
        attempt = nil
        deadline?.cancel()
        deadline = nil
        current.continuation.resume(returning: started)
    }
}
