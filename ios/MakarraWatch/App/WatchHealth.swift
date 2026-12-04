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
/// - a workout with `recorder == .watch` binds the running session to its draft,
/// - `.saved` for the bound draft saves once, `.discarded` discards,
/// - a session the phone did not pick (fallback to `.phone`, or no draft) is discarded,
/// - a bound session the system ended starts again for the same draft: only a running session
///   keeps the app alive with the wrist down, and with it the rest haptic.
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
    static let bindTimeout: TimeInterval = 60

    @ObservationIgnored private let recorder: any WatchWorkoutRecorder
    @ObservationIgnored private let now: @Sendable () -> Date
    /// Drafts already saved or discarded, so a repeated ending does nothing.
    @ObservationIgnored private var closed: [String] = []
    @ObservationIgnored private var context: WatchContext = .idle
    /// Serialises the HealthKit calls, so a save never races a bind.
    @ObservationIgnored private var queue: Task<Void, Never>?

    init(recorder: any WatchWorkoutRecorder, now: @escaping @Sendable () -> Date = { Date() }) {
        self.recorder = recorder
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
        }
    }

    /// This app relaunched with a session still running.
    func recover() {
        enqueue { [self] in
            guard state == .none, let recovered = await recorder.recover() else { return }
            state = recovered.clientRequestID.map(State.bound) ?? .unbound(since: now())
            await follow()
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
        guard state != .none else { return }
        let ending: WatchEnding? = switch context {
        case .ended(let ending): ending
        case .workout(let snapshot): snapshot.ended
        case .idle: nil
        }
        if case .bound(let id) = state, let ending, ending.clientRequestID == id {
            return await close(id, saving: ending.outcome == .saved, at: ending.at)
        }
        switch context {
        case .workout(let snapshot):
            guard let id = snapshot.clientRequestID, !closed.contains(id) else { return }
            switch (state, snapshot.recorder) {
            case (.unbound, .watch):
                await recorder.bind(to: id)
                state = .bound(id)
            case (.bound(let bound), .watch) where bound == id:
                break
            default:
                // The phone records, or the session belongs to another draft.
                await drop()
            }
        case .ended, .idle:
            // A bound session waits for its ending: the phone sends it with every later context.
            // An unbound one gets a minute for the phone's snapshot.
            guard case .unbound(let since) = state, now().timeIntervalSince(since) >= Self.bindTimeout else { return }
            await drop()
        }
    }

    private func close(_ id: String, saving: Bool, at date: Date) async {
        closed.append(id)
        if closed.count > 20 { closed.removeFirst() }
        if saving {
            _ = await recorder.save(endingAt: date)
        } else {
            await recorder.discard()
        }
        reset()
    }

    private func drop() async {
        await recorder.discard()
        reset()
    }

    private func reset() {
        state = .none
        heartRate = nil
    }
}

enum HeartRateText {
    /// "128 SPM" (Schläge pro Minute, as the Apple Watch shows it in German); nil without a reading.
    static func format(_ bpm: Double?) -> String? {
        guard let bpm, bpm.isFinite, bpm > 0 else { return nil }
        return String(localized: "\(Int(bpm.rounded())) SPM")
    }
}
