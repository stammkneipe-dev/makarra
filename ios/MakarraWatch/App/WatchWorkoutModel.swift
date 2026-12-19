import Foundation
import Observation

/// What the watch keeps queued until the phone confirms it, on disk so a fresh process can still
/// send the taps that were waiting when it went away (#20).
struct WatchOutboxState: Codable, Sendable, Equatable {
    var workoutID: String?
    var commands: [WatchCommand]
}

protocol WatchOutboxStore: Sendable {
    func load() -> WatchOutboxState?
    func save(_ state: WatchOutboxState?)
}

/// The app's outbox file in Application Support, written atomically before any transfer replaces
/// the previous queued one.
final class FileWatchOutboxStore: WatchOutboxStore, @unchecked Sendable {
    static let shared = FileWatchOutboxStore()
    private let url: URL
    private let lock = NSLock()

    init(fileName: String = "watch-outbox.json") {
        let base = (try? FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
            ?? FileManager.default.temporaryDirectory
        url = base.appending(path: fileName)
    }

    init(url: URL) {
        self.url = url
    }

    func load() -> WatchOutboxState? {
        lock.withLock {
            guard let data = try? Data(contentsOf: url) else { return nil }
            return try? JSONDecoder().decode(WatchOutboxState.self, from: data)
        }
    }

    func save(_ state: WatchOutboxState?) {
        lock.withLock {
            guard let state, !state.commands.isEmpty else {
                try? FileManager.default.removeItem(at: url)
                return
            }
            guard let data = try? JSONEncoder().encode(state) else { return }
            try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? data.write(to: url, options: .atomic)
        }
    }
}

/// In-memory outbox for tests and a launch that should not touch the disk.
final class MemoryWatchOutboxStore: WatchOutboxStore, @unchecked Sendable {
    private let lock = NSLock()
    private var state: WatchOutboxState?

    init(_ state: WatchOutboxState? = nil) {
        self.state = state
    }

    func load() -> WatchOutboxState? { lock.withLock { state } }

    func save(_ state: WatchOutboxState?) { lock.withLock { self.state = state } }
}

/// The watch end of issue #69 phase 2b. It renders the phone's snapshot and sends commands; the
/// phone applies them and answers with a new snapshot. Reps and weight are edited here first, so
/// the Digital Crown stays smooth, and reach the phone once the crown rests.
///
/// The watch never waits for the phone: a tap goes into the outbox and the screen plays it forward
/// along the snapshot's steps at once, rest and haptic included. The whole outbox goes out with
/// every tap and on every reconnect until a snapshot lists the commands as applied, so a locked or
/// suspended phone catches up later, in order and once. The outbox survives a relaunch (#20).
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
        /// The projected steps ran out before every set was counted off: the phone must reconnect
        /// to confirm the rest instead of pretending the workout is done (#21).
        case waiting(WatchSnapshot, remaining: Int)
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
    /// How long a finish may stay unconfirmed or "saving" before the watch offers the retry
    /// again instead of staying on the spinner forever (#19).
    static let finishTimeout: TimeInterval = 30
    /// This watch build's version, stamped on every outbox batch for the phone's diagnostics.
    static let appVersion: String? = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String

    @ObservationIgnored private let channel: any WatchChannel
    @ObservationIgnored private let now: @Sendable () -> Date
    @ObservationIgnored private let sleep: @Sendable (Duration) async throws -> Void
    @ObservationIgnored private let haptic: @MainActor () -> Void
    @ObservationIgnored private let newID: @Sendable () -> UUID
    @ObservationIgnored private let health: WatchHealth?
    @ObservationIgnored private let outboxStore: any WatchOutboxStore
    @ObservationIgnored private var phone: WatchContext = .idle
    @ObservationIgnored private var restAlarm: (end: Date, task: Task<Void, Never>)?
    @ObservationIgnored private var pendingEdit: Task<Void, Never>?
    @ObservationIgnored private var editedTarget: SetTarget?
    @ObservationIgnored private var revisions: [String: Int] = [:]
    @ObservationIgnored private var endedWorkoutIDs: [String] = []
    @ObservationIgnored private var outboxWorkoutID: String?
    @ObservationIgnored private var phoneFinishingSince: Date?

    init(
        channel: any WatchChannel,
        now: @escaping @Sendable () -> Date = { Date() },
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
        haptic: @escaping @MainActor () -> Void = {},
        newID: @escaping @Sendable () -> UUID = { UUID() },
        health: WatchHealth? = nil,
        outboxStore: any WatchOutboxStore = FileWatchOutboxStore.shared
    ) {
        self.channel = channel
        self.now = now
        self.sleep = sleep
        self.haptic = haptic
        self.newID = newID
        self.health = health
        self.outboxStore = outboxStore
        if let state = outboxStore.load() {
            outbox = state.commands
            outboxWorkoutID = state.workoutID
        }
        channel.onReceive = { [weak self] data in self?.receive(data) }
        channel.onConnect = { [weak self] in self?.flush() }
    }

    /// The rest counts as over once its end date has passed, even before the phone says so.
    func screen(at date: Date) -> Screen {
        guard case .workout(let snapshot) = context else { return .startOnPhone }
        if saving(at: date) { return .saving(snapshot) }
        if let running = snapshot.stopwatch { return .stopwatch(snapshot, running) }
        if let end = snapshot.restEndsAt, end > date { return .rest(snapshot, endsAt: end) }
        if let next = snapshot.next { return .set(snapshot, next) }
        let remaining = max(0, snapshot.setsTotal - snapshot.setsDone)
        if remaining > 0 { return .waiting(snapshot, remaining: remaining) }
        return .done(snapshot)
    }

    var screen: Screen { screen(at: now()) }

    /// A finish is on its way to the phone, or the phone is saving: until `.saved` ends the
    /// workout, or a confirmed finish leaves it running because the save failed on the phone.
    /// A finish older than `finishTimeout` no longer holds the screen hostage (#19).
    func saving(at date: Date) -> Bool {
        guard case .workout = phone else { return false }
        if let finish = outbox.last(where: { if case .finish = $0.action { true } else { false } }),
           date.timeIntervalSince(finish.sentAt ?? date) < Self.finishTimeout {
            return true
        }
        if let since = phoneFinishingSince, date.timeIntervalSince(since) < Self.finishTimeout {
            return true
        }
        return false
    }

    var saving: Bool { saving(at: now()) }

    /// The phone answered a finish with a definitive POST failure; the watch stops saving and can
    /// try again or let the phone's own retry run (#19).
    var finishFailed: Bool {
        guard case .workout(let snapshot) = phone else { return false }
        return snapshot.finishFailed == true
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
        switch next {
        case .workout(let snapshot):
            let id = snapshot.clientRequestID ?? ""
            if !id.isEmpty, let revision = snapshot.revision {
                if let last = revisions[id], revision < last { return }
                revisions[id] = max(revisions[id] ?? revision, revision)
                if revisions.count > 20 { revisions.removeValue(forKey: revisions.keys.first ?? id) }
            }
            if !id.isEmpty, endedWorkoutIDs.contains(id) {
                // A late workout context for the workout that already ended must not reopen it.
                return
            }
            if let queued = outboxWorkoutID, !id.isEmpty, queued != id {
                outbox = []
            }
            if !id.isEmpty { outboxWorkoutID = id }
            phone = next
            health?.apply(next)
            if snapshot.steps != nil, let applied = snapshot.applied {
                outbox.removeAll { applied.contains($0.id) }
            } else {
                // No workout any more, or a 2b phone that cannot confirm: nothing left to replay.
                outbox = []
            }
            persistOutbox()
            refresh()
        case .ended(let ending):
            if case .workout(let current) = phone, let id = current.clientRequestID, id != ending.clientRequestID { return }
            if !endedWorkoutIDs.contains(ending.clientRequestID) {
                endedWorkoutIDs.append(ending.clientRequestID)
                if endedWorkoutIDs.count > 20 { endedWorkoutIDs.removeFirst() }
            }
            phone = next
            health?.apply(next)
            outbox = []
            outboxWorkoutID = nil
            persistOutbox()
            refresh()
        case .idle:
            phone = next
            health?.apply(next)
            outbox = []
            outboxWorkoutID = nil
            persistOutbox()
            refresh()
        }
    }

    func setReps(_ value: Int) {
        reps = SetLimits.reps(value)
        scheduleEdit()
    }

    func setWeight(_ value: Double) {
        guard value.isFinite else { return }
        // Hundredths, as the phone stores them (#312): a 61.25 kg set keeps its fraction, and
        // repeated steps never leave float noise like 62.499999.
        weightKg = (SetLimits.weightKg(value) * 100).rounded() / 100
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
        case .startOnPhone, .rest, .done, .waiting, .saving:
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

    /// The Health session bound to this draft; tells the phone it may pick the watch as recorder (#24).
    func recordingStarted(_ workout: String) {
        guard case .workout(let snapshot) = context, snapshot.clientRequestID == workout else { return }
        send(.recording(workout: workout))
    }

    func recordingStarted() {
        guard case .workout(let snapshot) = context, let workout = snapshot.clientRequestID else { return }
        recordingStarted(workout)
    }

    /// The watch finished processing an ending; the phone stops repeating it and can fall back
    /// when the watch could not save (#6, #7).
    func endingResult(workout: String, result: WatchEndingResult) {
        send(.endingResult(workout: workout, result: result))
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
            phoneFinishingSince = nil
            return
        }
        if snapshot.finishing == true {
            if phoneFinishingSince == nil { phoneFinishingSince = now() }
        } else {
            phoneFinishingSince = nil
        }
        let played = snapshot.playing(outbox)
        context = .workout(played)
        // The stopwatch's target buzzes like a rest end; the stopwatch keeps counting.
        scheduleAlarm(played.stopwatch?.targetAt ?? played.restEndsAt)
        // A new set, or the phone changed the one shown: take its values, repaired into the
        // shared Worker bounds (#11). Own edits on the shown set stay until they are sent.
        if let set = played.next, set.target != editedTarget || pendingEdit == nil {
            reps = SetLimits.reps(set.reps)
            weightKg = set.weightKg.map { SetLimits.weightKg($0) }
            editedTarget = set.target
        }
    }

    private func persistOutbox() {
        if outbox.isEmpty {
            outboxStore.save(nil)
        } else {
            outboxStore.save(WatchOutboxState(workoutID: outboxWorkoutID, commands: outbox))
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
        case .skipRest, .finish, .recording, .endingResult: nil
        }
        if let target { outbox.removeAll { $0.action.edits(target) } }
        if case .finish = action {
            outbox.removeAll { if case .finish = $0.action { true } else { false } }
        }
        switch action {
        case .recording(let workout), .endingResult(let workout, _):
            outboxWorkoutID = workout
        default:
            if case .workout(let snapshot) = phone, let id = snapshot.clientRequestID { outboxWorkoutID = id }
        }
        outbox.append(WatchCommand(id: newID(), action: action, sentAt: now()))
        // Persist before flushing: transferUserInfo cancels the previous queued transfer (#20).
        persistOutbox()
        refresh()
        flush()
    }
}
