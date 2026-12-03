import Foundation
import HealthKit

/// A live strength workout in Apple Health while the Kraft tab runs one. Saving through the session
/// replaces the after-the-fact `HealthSync.exportStrength`, so a workout lands in Health once.
@MainActor
protocol WorkoutSessionController {
    /// Starts a session; false when HealthKit refused one.
    func start(at date: Date) async -> Bool
    /// Stops the session and saves the workout under `syncIdentifier` (the draft's
    /// `client_request_id`). False when no session ran or saving failed.
    func finish(at date: Date, syncIdentifier: String) async -> Bool
    /// Ends the session without saving anything.
    func discard() async
    /// Reattaches a session that outlived a crash of the app. True only when HealthKit handed one
    /// back; a session this process started is not a recovery.
    func recover() async -> Bool
}

/// Ties one controller to the drafts of a `TrainingModel`. Starting and recovering run as tasks so
/// the model stays synchronous; finish and discard wait for them and only touch a session that runs.
@MainActor
final class WorkoutSessionLink {
    private let controller: any WorkoutSessionController
    /// Whether a session runs for the current draft.
    private var running: Task<Bool, Never>?

    init(_ controller: any WorkoutSessionController) {
        self.controller = controller
    }

    func settle() async {
        _ = await running?.value
    }

    /// Chained, so a recovery still running at launch has settled before a new session starts.
    func start(at date: Date) {
        let previous = running
        let controller = controller
        running = Task {
            _ = await previous?.value
            return await controller.start(at: date)
        }
    }

    /// After a crash HealthKit keeps the session alive. It belongs to the saved draft if there is
    /// one; without a draft nothing can finish it, so it ends unsaved.
    func recover(hasDraft: Bool) {
        let controller = controller
        running = Task {
            guard await controller.recover() else { return false }
            guard hasDraft else {
                await controller.discard()
                return false
            }
            return true
        }
    }

    /// Saves the workout through the session. False when none ran or saving failed.
    func finish(at date: Date, syncIdentifier: String) async -> Bool {
        guard await takeRunning() else { return false }
        return await controller.finish(at: date, syncIdentifier: syncIdentifier)
    }

    func discard() async {
        guard await takeRunning() else { return }
        await controller.discard()
    }

    private func takeRunning() async -> Bool {
        let ran = await running?.value ?? false
        running = nil
        return ran
    }
}

/// One per process, because HealthKit allows one active workout session per app. Tests use a fake.
@MainActor
final class SystemWorkoutSession: WorkoutSessionController {
    static let shared = SystemWorkoutSession()

    private let store = HKHealthStore()
    private var session: HKWorkoutSession?
    private var builder: HKLiveWorkoutBuilder?
    /// The session's delegate. HealthKit holds it weakly, so it lives here; one per session, so a
    /// state left over from an earlier session never ends the wait in `finish`.
    private var relay: StateRelay?

    /// How long `finish` waits for the session to report `.stopped` before it saves anyway.
    private static let stopTimeout: Duration = .seconds(5)

    private init() {}

    func start(at date: Date) async -> Bool {
        guard session == nil, HKHealthStore.isHealthDataAvailable() else { return session != nil }
        let configuration = HKWorkoutConfiguration()
        configuration.activityType = .traditionalStrengthTraining
        configuration.locationType = .indoor
        guard let next = try? HKWorkoutSession(healthStore: store, configuration: configuration) else { return false }
        let collector = attach(next)
        next.startActivity(with: date)
        do {
            try await collector.beginCollection(at: date)
            return true
        } catch {
            next.end()
            detach()
            return false
        }
    }

    func finish(at date: Date, syncIdentifier: String) async -> Bool {
        guard let session, let builder, let relay else { return false }
        detach()
        session.stopActivity(with: date)
        await relay.waitUntilStopped(session, timeout: Self.stopTimeout)
        defer { session.end() }
        do {
            try await builder.endCollection(at: date)
            try await builder.addMetadata(WorkoutMetadata.sync(syncIdentifier, version: WorkoutSyncVersion.phone))
            _ = try await builder.finishWorkout()
            return true
        } catch {
            return false
        }
    }

    func discard() async {
        guard let session, let builder else { return }
        detach()
        builder.discardWorkout()
        session.end()
    }

    func recover() async -> Bool {
        guard session == nil, HKHealthStore.isHealthDataAvailable(),
              let recovered = try? await store.recoverActiveWorkoutSession()
        else { return false }
        // The session and builder come back in their old state; only the data source is new.
        attach(recovered)
        return true
    }

    @discardableResult
    private func attach(_ next: HKWorkoutSession) -> HKLiveWorkoutBuilder {
        let collector = next.associatedWorkoutBuilder()
        collector.dataSource = HKLiveWorkoutDataSource(healthStore: store, workoutConfiguration: next.workoutConfiguration)
        let delegate = StateRelay()
        next.delegate = delegate
        relay = delegate
        session = next
        builder = collector
        return collector
    }

    private func detach() {
        session = nil
        builder = nil
        relay = nil
    }
}

/// Forwards session state changes, which HealthKit reports on a background queue, as a stream.
private final class StateRelay: NSObject, HKWorkoutSessionDelegate, Sendable {
    private let changes: AsyncStream<HKWorkoutSessionState>
    private let continuation: AsyncStream<HKWorkoutSessionState>.Continuation

    override init() {
        (changes, continuation) = AsyncStream.makeStream(bufferingPolicy: .bufferingNewest(1))
    }

    /// Returns once the session is stopped or ended, or after `timeout`.
    func waitUntilStopped(_ session: HKWorkoutSession, timeout: Duration) async {
        guard !Self.isStopped(session.state) else { return }
        let changes = changes
        await withTaskGroup(of: Void.self) { group in
            group.addTask {
                for await state in changes where Self.isStopped(state) { return }
            }
            group.addTask { try? await Task.sleep(for: timeout) }
            await group.next()
            group.cancelAll()
        }
    }

    func workoutSession(_ workoutSession: HKWorkoutSession, didChangeTo toState: HKWorkoutSessionState, from fromState: HKWorkoutSessionState, date: Date) {
        continuation.yield(toState)
    }

    func workoutSession(_ workoutSession: HKWorkoutSession, didFailWithError error: any Error) {}

    private static func isStopped(_ state: HKWorkoutSessionState) -> Bool {
        state == .stopped || state == .ended
    }
}

/// `HKMetadataKeySyncIdentifier` and `HKMetadataKeySyncVersion` for a Makarra workout. HealthKit
/// keeps one object per identifier from this source and replaces it only by a higher version, so a
/// retried save cannot add a second workout.
enum WorkoutMetadata {
    static func sync(_ identifier: String, version: Int) -> [String: Any] {
        [HKMetadataKeySyncIdentifier: identifier, HKMetadataKeySyncVersion: version]
    }
}
