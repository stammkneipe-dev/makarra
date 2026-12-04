import Foundation
import HealthKit

/// The primary strength workout session on the watch, mirrored to the iPhone (ADR-014). The
/// workout's sync identifier is added when the session is bound, so a recovered session knows its
/// draft and a second save of the same draft replaces instead of adding.
@MainActor
final class SystemWatchRecorder: NSObject, WatchWorkoutRecorder {
    static let shared = SystemWatchRecorder()

    var onHeartRate: (@MainActor (Double) -> Void)?
    var onEnded: (@MainActor () -> Void)?

    private let store = HKHealthStore()
    private var session: HKWorkoutSession?
    private var builder: HKLiveWorkoutBuilder?

    nonisolated private static let heartRate = HKQuantityType(.heartRate)
    nonisolated private static let bpm = HKUnit.count().unitDivided(by: .minute())

    /// Asked in the foreground at first launch; HealthKit shows its sheet once.
    func requestAccess() async {
        guard HKHealthStore.isHealthDataAvailable() else { return }
        try? await store.requestAuthorization(
            toShare: [HKObjectType.workoutType()],
            read: [Self.heartRate, HKQuantityType(.activeEnergyBurned)]
        )
    }

    func start() async -> Bool {
        guard session == nil, HKHealthStore.isHealthDataAvailable(),
              store.authorizationStatus(for: HKObjectType.workoutType()) == .sharingAuthorized
        else { return false }
        let configuration = HKWorkoutConfiguration()
        configuration.activityType = .traditionalStrengthTraining
        configuration.locationType = .indoor
        guard let next = try? HKWorkoutSession(healthStore: store, configuration: configuration) else { return false }
        let collector = attach(next)
        let date = Date()
        next.startActivity(with: date)
        do {
            try await collector.beginCollection(at: date)
        } catch {
            next.end()
            detach()
            return false
        }
        // The mirror is only the phone's start handshake. Without it the phone falls back to
        // `.phone` and the snapshot discards this session; ending it here would also end the
        // session a restart after a failure needs.
        try? await next.startMirroringToCompanionDevice()
        return true
    }

    func recover() async -> RecoveredWorkout? {
        guard session == nil, HKHealthStore.isHealthDataAvailable(),
              let recovered = try? await store.recoverActiveWorkoutSession()
        else { return nil }
        let collector = attach(recovered)
        return RecoveredWorkout(clientRequestID: collector.metadata[HKMetadataKeySyncIdentifier] as? String)
    }

    func bind(to clientRequestID: String) async {
        try? await builder?.addMetadata([
            HKMetadataKeySyncIdentifier: clientRequestID,
            HKMetadataKeySyncVersion: WorkoutSyncVersion.watch,
        ])
    }

    func save(endingAt date: Date) async -> Bool {
        guard let session, let builder else { return false }
        detach()
        let end = max(date, builder.startDate ?? date)
        session.stopActivity(with: end)
        defer { session.end() }
        do {
            try await builder.endCollection(at: end)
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

    private func attach(_ next: HKWorkoutSession) -> HKLiveWorkoutBuilder {
        let collector = next.associatedWorkoutBuilder()
        collector.dataSource = HKLiveWorkoutDataSource(healthStore: store, workoutConfiguration: next.workoutConfiguration)
        collector.delegate = self
        next.delegate = self
        session = next
        builder = collector
        return collector
    }

    /// The system ended the session (a failure, or the workout ended outside the app). Save and
    /// discard detach first, so this only sees ends nobody asked for.
    private func ended(_ ended: HKWorkoutSession) {
        guard ended === session else { return }
        detach()
        onEnded?()
    }

    private func detach() {
        session?.delegate = nil
        builder?.delegate = nil
        session = nil
        builder = nil
    }
}

extension SystemWatchRecorder: HKLiveWorkoutBuilderDelegate {
    nonisolated func workoutBuilder(_ workoutBuilder: HKLiveWorkoutBuilder, didCollectDataOf collectedTypes: Set<HKSampleType>) {
        guard collectedTypes.contains(Self.heartRate),
              let bpm = workoutBuilder.statistics(for: Self.heartRate)?.mostRecentQuantity()?.doubleValue(for: Self.bpm)
        else { return }
        Task { @MainActor in self.onHeartRate?(bpm) }
    }

    nonisolated func workoutBuilderDidCollectEvent(_ workoutBuilder: HKLiveWorkoutBuilder) {}
}

extension SystemWatchRecorder: HKWorkoutSessionDelegate {
    nonisolated func workoutSession(_ workoutSession: HKWorkoutSession, didChangeTo toState: HKWorkoutSessionState, from fromState: HKWorkoutSessionState, date: Date) {
        guard toState == .ended else { return }
        Task { @MainActor in self.ended(workoutSession) }
    }

    nonisolated func workoutSession(_ workoutSession: HKWorkoutSession, didFailWithError error: any Error) {
        guard workoutSession.state == .ended else { return }
        Task { @MainActor in self.ended(workoutSession) }
    }

    /// The phone went away mid-workout. The watch keeps recording; HealthKit reconnects the mirror.
    nonisolated func workoutSession(_ workoutSession: HKWorkoutSession, didDisconnectFromRemoteDeviceWithError error: (any Error)?) {}
}
