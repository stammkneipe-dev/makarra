import Foundation
import Observation

/// The watch end of issue #69 phase 2b. It renders the phone's snapshot and sends commands; the
/// phone applies them and answers with a new snapshot. Reps and weight are edited here first, so
/// the Digital Crown stays smooth, and reach the phone once the crown rests.
@MainActor
@Observable
final class WatchWorkoutModel {
    enum Screen: Equatable {
        case startOnPhone
        case set(WatchSnapshot, WatchSnapshot.NextSet)
        case rest(WatchSnapshot, endsAt: Date)
        case done(WatchSnapshot)
    }

    private(set) var context: WatchContext = .idle
    private(set) var reps = 0
    private(set) var weightKg: Double?

    static let weightStep = 2.5
    static let editDelay: Duration = .milliseconds(600)

    @ObservationIgnored private let channel: any WatchChannel
    @ObservationIgnored private let now: @Sendable () -> Date
    @ObservationIgnored private let sleep: @Sendable (Duration) async throws -> Void
    @ObservationIgnored private let haptic: @MainActor () -> Void
    @ObservationIgnored private let newID: @Sendable () -> UUID
    @ObservationIgnored private let health: WatchHealth?
    @ObservationIgnored private var restAlarm: (end: Date, task: Task<Void, Never>)?
    @ObservationIgnored private var pendingEdit: Task<Void, Never>?
    @ObservationIgnored private var editedTarget: SetTarget?

    init(
        channel: any WatchChannel,
        now: @escaping @Sendable () -> Date = { Date() },
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
        haptic: @escaping @MainActor () -> Void = {},
        newID: @escaping @Sendable () -> UUID = { UUID() },
        health: WatchHealth? = nil
    ) {
        self.channel = channel
        self.now = now
        self.sleep = sleep
        self.haptic = haptic
        self.newID = newID
        self.health = health
        channel.onReceive = { [weak self] data in self?.receive(data) }
    }

    /// The rest counts as over once its end date has passed, even before the phone says so.
    func screen(at date: Date) -> Screen {
        guard case .workout(let snapshot) = context else { return .startOnPhone }
        if let end = snapshot.restEndsAt, end > date { return .rest(snapshot, endsAt: end) }
        guard let next = snapshot.next else { return .done(snapshot) }
        return .set(snapshot, next)
    }

    var screen: Screen { screen(at: now()) }

    /// The current heart rate while this watch records the workout, e.g. "128 SPM".
    var heartRate: String? { HeartRateText.format(health?.heartRate) }

    func receive(_ data: Data) {
        guard let next = WatchWire.decode(WatchContext.self, from: data) else { return }
        apply(next)
    }

    func apply(_ next: WatchContext) {
        context = next
        health?.apply(next)
        guard case .workout(let snapshot) = next else {
            scheduleAlarm(nil)
            editedTarget = nil
            return
        }
        scheduleAlarm(snapshot.restEndsAt)
        // A new set, or the phone changed the one shown: take its values. Own edits on the shown
        // set stay until the phone echoes them.
        if let set = snapshot.next, set.target != editedTarget || pendingEdit == nil {
            reps = set.reps
            weightKg = set.weightKg
            editedTarget = set.target
        }
    }

    func setReps(_ value: Int) {
        reps = min(max(value, 0), 999)
        scheduleEdit()
    }

    func setWeight(_ value: Double) {
        weightKg = min(max(value, 0), 1000)
        scheduleEdit()
    }

    func complete() {
        guard case .set(_, let set) = screen else { return }
        pendingEdit?.cancel()
        pendingEdit = nil
        send(.complete(set.target, reps: reps, weightKg: weightKg))
    }

    func skipRest() {
        send(.skipRest)
    }

    /// Waits until the scheduled edit was sent or cancelled.
    func settleEdit() async {
        await pendingEdit?.value
    }

    /// Waits until the rest alarm fired or was cancelled.
    func settleAlarm() async {
        await restAlarm?.task.value
    }

    private func scheduleEdit() {
        guard case .set(_, let set) = screen else { return }
        editedTarget = set.target
        pendingEdit?.cancel()
        let sleep = sleep
        pendingEdit = Task { [weak self] in
            try? await sleep(Self.editDelay)
            guard !Task.isCancelled, let self else { return }
            pendingEdit = nil
            send(.edit(set.target, reps: reps, weightKg: weightKg))
        }
    }

    /// One task per rest end. It only fires while the app runs; a recording workout session keeps
    /// it running with the wrist down (ADR-014).
    private func scheduleAlarm(_ end: Date?) {
        guard restAlarm?.end != end else { return }
        restAlarm?.task.cancel()
        restAlarm = nil
        guard let end else { return }
        let delay = end.timeIntervalSince(now())
        guard delay > 0 else { return }
        let sleep = sleep
        let task = Task { [weak self] in
            try? await sleep(.seconds(delay))
            guard !Task.isCancelled, let self else { return }
            haptic()
        }
        restAlarm = (end, task)
    }

    private func send(_ action: WatchCommand.Action) {
        guard let data = WatchWire.encode(WatchCommand(id: newID(), action: action)) else { return }
        channel.deliver(data)
    }
}
