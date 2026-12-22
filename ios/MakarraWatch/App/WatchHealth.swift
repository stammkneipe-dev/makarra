import Foundation
import Observation

/// The watch's Health workout as the coordinator sees it. HealthKit stays in
/// `SystemWatchRecorder`; tests use a fake.
@MainActor
protocol WatchWorkoutRecorder: AnyObject {
    /// Called with each new heart rate in beats per minute.
    var onHeartRate: (@MainActor (Double) -> Void)? { get set }
    /// Called when the session ended without `save` or `discard`, e.g. after a HealthKit failure.
    var onEnded: (@MainActor () -> Void)? { get set }
    /// Starts the primary session and mirrors it to the phone. False without Health access.
    func start() async -> Bool
    /// The session that outlived a crash of this app, with the draft id it was bound to.
    func recover() async -> RecoveredWorkout?
    /// Ties the running session to a phone draft; the id goes into the workout's metadata.
    func bind(to clientRequestID: String) async
    /// Ends the session at `date` and saves the workout. False when saving failed.
    func save(endingAt date: Date) async -> Bool
    /// Ends the session without saving.
    func discard() async
}

struct RecoveredWorkout: Equatable, Sendable {
    let clientRequestID: String?
}

/// Owns the decision what happens to the watch's Health workout (ADR-014). The phone decides who
/// records and when the workout ended; this only follows its contexts:
/// - a workout with `recorder == .watch` binds the running session to its draft and acknowledges
///   that draft to the phone,
/// - `.saved` for the bound draft saves once, `.discarded` discards, and the result goes back to
///   the phone so it can stop repeating the ending or fall back to its own export (#6, #7),
/// - a session the phone did not pick (fallback to `.phone`, or no draft) is discarded,
/// - a bound session the system ended starts again for the same draft: only a running session
///   keeps the app alive with the wrist down, and with it the rest haptic,
/// - an unbound session gets `bindTimeout`, checked by a scheduled deadline rather than only
///   when another context happens to arrive (#18).
@MainActor
@Observable
final class WatchHealth {
    enum State: Equatable {
        case none
        /// Started by the phone's `startWatchApp`, before its snapshot named the draft.
        case unbound(since: Date)
        case bound(String)
    }

    private(set) var state: State = .none
    /// The latest heart rate, while a session runs.
    private(set) var heartRate: Double?

    /// How long a started session may wait for the phone's snapshot before it is dropped.
    static var bindTimeout: TimeInterval = 60

    /// Tells the phone this draft is bound to the watch's running Health session (#24).
    var onRecordingStarted: (@MainActor (String) -> Void)?
    /// Reports how the recording watch finished with an ending (#6, #7).
    var onEndingResult: (@MainActor (String, WatchEndingResult) -> Void)?

    @ObservationIgnored private let recorder: any WatchWorkoutRecorder
    @ObservationIgnored private let sleep: @Sendable (Duration) async throws -> Void
    @ObservationIgnored private let now: @Sendable () -> Date
    /// Drafts already saved or discarded with their result, so a repeated ending only re-acks.
    @ObservationIgnored private var closedResults: [String: WatchEndingResult] = [:]
    @ObservationIgnored private var closedOrder: [String] = []
    @ObservationIgnored private var acknowledged: [String] = []
    @ObservationIgnored private var context: WatchContext = .idle
    /// True once the phone sent any context, so a recovered bound session is not mistaken for a
    /// phone fallback before the first snapshot arrives.
    @ObservationIgnored private var receivedContext = false
    /// Serialises the HealthKit calls, so a save never races a bind.
    @ObservationIgnored private var queue: Task<Void, Never>?
    @ObservationIgnored private var bindDeadline: Task<Void, Never>?

    init(
        recorder: any WatchWorkoutRecorder,
        now: @escaping @Sendable () -> Date = { Date() },
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) }
    ) {
        self.recorder = recorder
        self.sleep = sleep
        self.now = now
        recorder.onHeartRate = { [weak self] bpm in
            guard let self, state != .none else { return }
            heartRate = bpm
        }
        recorder.onEnded = { [weak self] in self?.sessionEnded() }
    }

    /// Waits until every queued HealthKit call is done.
    func settle() async {
        await queue?.value
    }

    /// The phone woke this app with a workout configuration.
    func startRequested() {
        enqueue { [self] in
            guard state == .none, await recorder.start() else { return }
            state = .unbound(since: now())
            await follow()
            scheduleBindDeadline()
        }
    }

    /// This app relaunched with a session still running.
    func recover() {
        enqueue { [self] in
            guard state == .none, let recovered = await recorder.recover() else { return }
            state = recovered.clientRequestID.map(State.bound) ?? .unbound(since: now())
            await follow()
            scheduleBindDeadline()
        }
    }

    private func sessionEnded() {
        enqueue { [self] in
            guard case .bound(let id) = state, await recorder.start() else { return reset() }
            await recorder.bind(to: id)
            await follow()
        }
    }

    func apply(_ next: WatchContext) {
        context = next
        receivedContext = true
        enqueue { [self] in await follow() }
    }

    private func enqueue(_ work: @escaping @MainActor () async -> Void) {
        let previous = queue
        queue = Task {
            await previous?.value
            await work()
        }
    }

    private func follow() async {
        let ending = ending(from: context)
        if let ending, let result = closedResults[ending.clientRequestID] {
            // The phone did not hear the result (or the ack was lost): repeat it, never save twice.
            onEndingResult?(ending.clientRequestID, result)
        }
        guard state != .none else { return }
        if case .bound(let id) = state, let ending, ending.clientRequestID == id {
            await close(id, ending: ending)
            return
        }
        switch context {
        case .workout(let snapshot):
            guard let id = snapshot.clientRequestID, closedResults[id] == nil else { return }
            switch (state, snapshot.recorder) {
            case (.unbound, .watch):
                await recorder.bind(to: id)
                state = .bound(id)
                cancelBindDeadline()
                acknowledgeRecording(id)
            case (.bound(let bound), .watch) where bound == id:
                acknowledgeRecording(id)
            default:
                // The phone records, or the session belongs to another draft.
                await drop()
            }
        case .ended:
            // A bound session waits for its ending: the phone sends it with every later context.
            // An unbound one gets a minute for the phone's snapshot.
            guard case .unbound(let since) = state, now().timeIntervalSince(since) >= Self.bindTimeout else { return }
            await drop()
        case .idle:
            // No running workout and no ending from the phone: a session still bound on the watch
            // belongs to a phone fallback or stale link and must not keep recording or save a
            // duplicate. Before the first context, a recovered session keeps waiting for the phone.
            if receivedContext, case .bound = state {
                await drop()
                return
            }
            guard case .unbound(let since) = state, now().timeIntervalSince(since) >= Self.bindTimeout else { return }
            await drop()
        }
    }

    private func ending(from context: WatchContext) -> WatchEnding? {
        switch context {
        case .ended(let ending): ending
        case .workout(let snapshot): snapshot.ended
        case .idle: nil
        }
    }

    private func acknowledgeRecording(_ id: String) {
        guard !acknowledged.contains(id) else { return }
        acknowledged.append(id)
        if acknowledged.count > 20 { acknowledged.removeFirst() }
        onRecordingStarted?(id)
    }

    /// A deadline tied to this unbound session, so losing the phone never leaves a recording
    /// running indefinitely without another event (#18).
    private func scheduleBindDeadline() {
        cancelBindDeadline()
        guard case .unbound(let since) = state else { return }
        let remaining = max(0, Self.bindTimeout - now().timeIntervalSince(since))
        let sleep = sleep
        bindDeadline = Task { [weak self] in
            try? await sleep(.seconds(remaining))
            guard !Task.isCancelled, let self else { return }
            self.enqueue { [weak self] in
                guard let self, case .unbound(let since) = self.state,
                      self.now().timeIntervalSince(since) >= Self.bindTimeout
                else { return }
                await self.drop()
            }
        }
    }

    private func cancelBindDeadline() {
        bindDeadline?.cancel()
        bindDeadline = nil
    }

    private func close(_ id: String, ending: WatchEnding) async {
        if let known = closedResults[id] {
            onEndingResult?(id, known)
            return
        }
        let result: WatchEndingResult
        if ending.outcome == .saved {
            result = await recorder.save(endingAt: ending.at) ? .saved : .saveFailed
        } else {
            await recorder.discard()
            result = .discarded
        }
        closedResults[id] = result
        closedOrder.append(id)
        if closedOrder.count > 20 { closedResults.removeValue(forKey: closedOrder.removeFirst()) }
        reset()
        onEndingResult?(id, result)
    }

    private func drop() async {
        await recorder.discard()
        reset()
    }

    private func reset() {
        state = .none
        heartRate = nil
        cancelBindDeadline()
    }
}

enum HeartRateText {
    /// "128 SPM" (Schläge pro Minute, as the Apple Watch shows it in German); nil without a reading.
    static func format(_ bpm: Double?) -> String? {
        guard let bpm, bpm.isFinite, bpm > 0 else { return nil }
        return String(localized: "\(Int(bpm.rounded())) SPM")
    }
}
