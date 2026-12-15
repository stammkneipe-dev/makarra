import Foundation
import Observation

/// The watch end of issue #69 phase 2b. It renders the phone's snapshot and sends commands; the
/// phone applies them and answers with a new snapshot. Reps and weight are edited here first, so
/// the Digital Crown stays smooth, and reach the phone once the crown rests.
///
/// The watch never waits for the phone: a tap goes into the outbox and the screen plays it forward
/// along the snapshot's steps at once, rest and haptic included. The whole outbox goes out with
/// every tap and on every reconnect until a snapshot lists the commands as applied, so a locked or
/// suspended phone catches up later, in order and once.
@MainActor
@Observable
final class WatchWorkoutModel {
    enum Screen: Equatable {
        case startOnPhone
        case set(WatchSnapshot, WatchSnapshot.NextSet)
        /// A time or cardio set counting up on the phone (issue #93); "Stopp" completes it.
        case stopwatch(WatchSnapshot, WatchStopwatch)
        case rest(WatchSnapshot, endsAt: Date)
        case done(WatchSnapshot)
        /// "Training beenden" was sent; the phone saves the workout and answers with `.saved` (#223).
        case saving(WatchSnapshot)
    }

    /// The phone's last context with the unconfirmed commands played forward.
    private(set) var context: WatchContext = .idle
    private(set) var reps = 0
    private(set) var weightKg: Double?
    /// Taps the phone has not confirmed yet, oldest first.
    private(set) var outbox: [WatchCommand] = []

    /// Same 1 kg as the phone's weight buttons (`WeightInput.step`).
    static let weightStep = 1.0
    static let editDelay: Duration = .milliseconds(600)
    /// How long a tap may go unconfirmed before the watch says it is not connected.
    static let confirmTimeout: TimeInterval = 10
    /// This watch build's version, stamped on every outbox batch for the phone's diagnostics.
    static let appVersion: String? = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String

    @ObservationIgnored private let channel: any WatchChannel
    @ObservationIgnored private let now: @Sendable () -> Date
    @ObservationIgnored private let sleep: @Sendable (Duration) async throws -> Void
    @ObservationIgnored private let haptic: @MainActor () -> Void
    @ObservationIgnored private let newID: @Sendable () -> UUID
    @ObservationIgnored private let health: WatchHealth?
    @ObservationIgnored private var phone: WatchContext = .idle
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
        channel.onConnect = { [weak self] in self?.flush() }
    }

    /// The rest counts as over once its end date has passed, even before the phone says so.
    func screen(at date: Date) -> Screen {
        guard case .workout(let snapshot) = context else { return .startOnPhone }
        if saving { return .saving(snapshot) }
        if let running = snapshot.stopwatch { return .stopwatch(snapshot, running) }
        if let end = snapshot.restEndsAt, end > date { return .rest(snapshot, endsAt: end) }
        guard let next = snapshot.next else { return .done(snapshot) }
        return .set(snapshot, next)
    }

    var screen: Screen { screen(at: now()) }

    /// A finish is on its way to the phone, or the phone is saving: until `.saved` ends the
    /// workout, or a confirmed finish leaves it running because the save failed on the phone.
    var saving: Bool {
        guard case .workout(let snapshot) = phone else { return false }
        return snapshot.finishing == true || outbox.contains { if case .finish = $0.action { true } else { false } }
    }

    /// "Training beenden" needs a done work set, as on the phone, and a phone that can take it.
    var canFinish: Bool {
        guard case .workout(let snapshot) = context else { return false }
        return snapshot.canFinish && !saving
    }

    /// True once the oldest unconfirmed tap waited longer than `confirmTimeout`.
    func disconnected(at date: Date) -> Bool {
        guard let oldest = outbox.first?.sentAt else { return false }
        return date.timeIntervalSince(oldest) > Self.confirmTimeout
    }

    /// The current heart rate while this watch records the workout, e.g. "128 SPM".
    var heartRate: String? { HeartRateText.format(health?.heartRate) }

    func receive(_ data: Data) {
        guard let next = WatchWire.decode(WatchContext.self, from: data) else { return }
        apply(next)
    }

    func apply(_ next: WatchContext) {
        phone = next
        health?.apply(next)
        if case .workout(let snapshot) = next, snapshot.steps != nil, let applied = snapshot.applied {
            outbox.removeAll { applied.contains($0.id) }
        } else {
            // No workout any more, or a 2b phone that cannot confirm: nothing left to replay.
            outbox = []
        }
        refresh()
    }

    func setReps(_ value: Int) {
        reps = min(max(value, 0), 999)
        scheduleEdit()
    }

    func setWeight(_ value: Double) {
        // Hundredths, as the phone stores them (#312): a 61.25 kg set keeps its fraction, and
        // repeated steps never leave float noise like 62.499999.
        weightKg = min(max((value * 100).rounded() / 100, 0), 1000)
        scheduleEdit()
    }

    /// One VoiceOver adjust step on the weight: 61.25 kg + 1 is 62.25 kg, not 62 kg (#312).
    func stepWeight(by steps: Double) {
        setWeight((weightKg ?? 0) + steps * Self.weightStep)
    }

    /// "Erledigt", "Start", or "Stopp": the phone checks the set off, or starts or stops its stopwatch.
    func complete() {
        switch screen {
        case .set(_, let set):
            pendingEdit?.cancel()
            pendingEdit = nil
            send(.complete(set.target, reps: reps, weightKg: weightKg))
        case .stopwatch(_, let running):
            send(.complete(running.target, reps: 1, weightKg: weightKg))
        case .startOnPhone, .rest, .done, .saving:
            return
        }
    }

    func skipRest() {
        send(.skipRest)
    }

    /// "Beenden" in the confirmation: the phone finishes the workout the watch shows, through the
    /// same path as its own button.
    func finish() {
        guard canFinish, case .workout(let snapshot) = context, let workout = snapshot.clientRequestID else { return }
        pendingEdit?.cancel()
        pendingEdit = nil
        send(.finish(workout: workout))
    }

    /// Sends every unconfirmed tap again, e.g. once the phone is reachable.
    func flush() {
        guard !outbox.isEmpty else { return }
        let stamped = outbox.map { command -> WatchCommand in
            var command = command
            command.appVersion = Self.appVersion
            return command
        }
        guard let data = WatchWire.encode(stamped) else { return }
        channel.deliver(data)
    }

    /// Waits until the scheduled edit was sent or cancelled.
    func settleEdit() async {
        await pendingEdit?.value
    }

    /// Waits until the rest alarm fired or was cancelled.
    func settleAlarm() async {
        await restAlarm?.task.value
    }

    private func refresh() {
        guard case .workout(let snapshot) = phone else {
            context = phone
            scheduleAlarm(nil)
            editedTarget = nil
            return
        }
        let played = snapshot.playing(outbox)
        context = .workout(played)
        // The stopwatch's target buzzes like a rest end; the stopwatch keeps counting.
        scheduleAlarm(played.stopwatch?.targetAt ?? played.restEndsAt)
        // A new set, or the phone changed the one shown: take its values. Own edits on the shown
        // set stay until they are sent.
        if let set = played.next, set.target != editedTarget || pendingEdit == nil {
            reps = set.reps
            weightKg = set.weightKg
            editedTarget = set.target
        }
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

    /// A newer complete or edit of a set carries its values, so older edits of it are dropped.
    private func send(_ action: WatchCommand.Action) {
        let target: SetTarget? = switch action {
        case .complete(let target, _, _), .edit(let target, _, _): target
        case .skipRest, .finish: nil
        }
        if let target { outbox.removeAll { $0.action.edits(target) } }
        outbox.append(WatchCommand(id: newID(), action: action, sentAt: now()))
        refresh()
        flush()
    }
}
