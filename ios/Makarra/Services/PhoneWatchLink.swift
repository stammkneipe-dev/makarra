import Foundation

/// Mirrors the workout draft to the watch. A nil draft shows the watch's start-on-phone screen.
@MainActor
protocol WatchMirror {
    func sync(_ draft: WorkoutDraft?)
    /// Tells a recording watch to save (after the server took the workout) or to discard it.
    func end(_ ending: WatchEnding)
    /// The same ending plus what the phone needs to export the workout itself if the watch's
    /// Health save fails (#7). Older mirrors keep only the ending.
    func end(_ ending: WatchEnding, fallback: WatchFallbackRecord?)
}

extension WatchMirror {
    func end(_ ending: WatchEnding, fallback: WatchFallbackRecord?) {
        end(ending)
    }
}

/// The active range and identifiers of a workout the watch recorded, kept until the watch reports
/// whether its Health save succeeded (#7).
struct WatchFallbackRecord: Codable, Sendable, Equatable {
    let workout: String
    let start: Date
    let end: Date
}

/// Endings and fallback work the phone must keep across a relaunch until the watch acknowledges
/// them (#6, #7).
struct WatchPendingState: Codable, Sendable, Equatable {
    var endings: [WatchEnding] = []
    var fallbacks: [String: WatchFallbackRecord] = [:]

    var isEmpty: Bool { endings.isEmpty && fallbacks.isEmpty }
}

/// In-memory fallback for test draft stores that do not keep a sidecar file. Keyed by the store
/// instance, so separate tests and separate accounts never see each other's pending endings.
final class WatchPendingMemory: @unchecked Sendable {
    static let shared = WatchPendingMemory()
    private let lock = NSLock()
    /// The store reference stays alive with its entry, so a freed store's address is never reused
    /// for another test's store and can never inherit its pending endings.
    private var states: [ObjectIdentifier: (owner: AnyObject, state: WatchPendingState)] = [:]

    func load<Store: DraftStore>(store: Store) -> WatchPendingState {
        let key = ObjectIdentifier(store as AnyObject)
        return lock.withLock { states[key]?.state ?? WatchPendingState() }
    }

    func save<Store: DraftStore>(_ state: WatchPendingState, store: Store) {
        let owner = store as AnyObject
        let key = ObjectIdentifier(owner)
        lock.withLock {
            if state.isEmpty {
                states.removeValue(forKey: key)
            } else {
                states[key] = (owner, state)
            }
        }
    }
}

/// What the phone did with a watch finish command (#19).
enum WatchFinishOutcome: Equatable, Sendable {
    case saved
    case failed(APIError)
    case ignored
}

/// What applying one watch command to the phone's draft did.
enum WatchApplyOutcome: Equatable {
    case committed
    case ignored
    case alreadyApplied
}

/// The phone end of issue #69 phase 2b: pushes a snapshot after every draft change and applies the
/// watch's commands through the training model, the same paths a tap takes.
@MainActor
final class PhoneWatchLink: WatchMirror {
    static let shared = PhoneWatchLink(channel: SystemWatchChannel.shared)

    private let channel: any WatchChannel
    private let model: @MainActor () -> TrainingModel?
    private let store: any DraftStore
    private let activity: any RestActivityController
    private let notifier: any RestNotifier
    private let now: @Sendable () -> Date
    private let fallback: @MainActor (WatchFallbackRecord) async -> Bool
    private let recorded: @MainActor (String) -> Void
    private var ledger = CommandLedger()
    /// The watch version of the newest command batch; nil until a watch sent one this launch.
    private(set) var lastWatchVersion: String?
    /// Nil until a model or the saved draft said what runs: pushing a guess would clear the watch.
    private var state: WatchContext?
    /// Endings this phone has not heard the recording watch acknowledge yet (#6). Repeated in
    /// every later context, and persisted with their fallback metadata across a relaunch.
    private var endings: [WatchEnding] = []
    private var fallbacks: [String: WatchFallbackRecord] = [:]
    private var ending: WatchEnding? { endings.last }
    /// A finish from the watch is saving; a duplicate arriving meanwhile is confirmed, and the
    /// watch keeps showing the save until the terminal result.
    private var finishing = false
    /// The draft whose finish POST failed for good; the next snapshot tells the watch (#19).
    private var finishFailedFor: String?
    /// Monotonic revision of the phone's contexts (#19).
    private var lastRevision = 0

    init(
        channel: any WatchChannel,
        model: @escaping @MainActor () -> TrainingModel? = { LiveTraining.model },
        store: any DraftStore = FileDraftStore(),
        activity: any RestActivityController = SystemRestActivity(),
        notifier: any RestNotifier = SystemRestNotifier(),
        now: @escaping @Sendable () -> Date = { Date() },
        fallback: (@MainActor (WatchFallbackRecord) async -> Bool)? = nil,
        recorded: @escaping @MainActor (String) -> Void = { workout in
            SystemWatchStarter.shared.acknowledge(workout: workout)
        }
    ) {
        self.channel = channel
        self.model = model
        self.store = store
        self.activity = activity
        self.notifier = notifier
        self.now = now
        self.fallback = fallback ?? { [model] record in
            guard let model = model() else { return false }
            return await model.watchHealthFallback(record)
        }
        self.recorded = recorded
        let pending = store.loadWatchPending()
        endings = pending.endings
        fallbacks = pending.fallbacks
        channel.onReceive = { [weak self] data in
            Task { await self?.receive(data) }
        }
        channel.onConnect = { [weak self] in self?.connected() }
    }

    func sync(_ draft: WorkoutDraft?) {
        guard let draft else {
            state = ending.map(WatchContext.ended) ?? .idle
            push()
            return
        }
        finishFailedFor = nil
        var snapshot = draft.watchSnapshot
        snapshot.ended = ending
        snapshot.applied = mergeApplied(draft.appliedWatchCommands ?? [], ledger.ids)
        state = .workout(snapshot)
        push()
    }

    private func mergeApplied(_ first: [UUID], _ second: [UUID]) -> [UUID] {
        var ids = first
        for id in second where !ids.contains(id) { ids.append(id) }
        return ids
    }

    func end(_ ending: WatchEnding) {
        end(ending, fallback: nil)
    }

    func end(_ ending: WatchEnding, fallback: WatchFallbackRecord?) {
        endings.removeAll { $0.clientRequestID == ending.clientRequestID }
        endings.append(ending)
        if let fallback {
            fallbacks[ending.clientRequestID] = fallback
        } else if ending.outcome == .discarded {
            fallbacks.removeValue(forKey: ending.clientRequestID)
        }
        persistPending()
        state = .ended(ending)
        push()
    }

    /// Applies each new command of the watch's batch once, in order, then confirms only committed
    /// commands in a snapshot. Unknown or repeated commands change nothing. Without a live model,
    /// after a cold background launch with the phone locked, the saved draft takes them. Each
    /// command changes the draft and its persisted command id before its first suspension, so a
    /// batch arriving meanwhile cannot reorder them and a replay after relaunch cannot repeat one
    /// (#5, #10).
    func receive(_ data: Data) async {
        guard let commands = WatchWire.commands(from: data) else { return }
        if let version = commands.compactMap(\.appVersion).last { lastWatchVersion = version }
        for command in commands {
            if ledger.contains(command.id) { continue }
            if await handleLinkCommand(command) {
                _ = ledger.admit(command.id)
                continue
            }
            if case .finish(let workout) = command.action {
                if model() == nil { continue }
                await handleFinish(command, workout: workout)
                continue
            }
            if isCommittedInDraft(command.id) {
                _ = ledger.admit(command.id)
                continue
            }
            if let model = model() {
                let outcome = await model.applyWatch(
                    command.action,
                    commandID: command.id,
                    at: command.sentAt.map { min($0, now()) }
                )
                if outcome == .committed || outcome == .alreadyApplied {
                    _ = ledger.admit(command.id)
                }
            } else {
                await applyWithoutModel(command)
            }
        }
        push()
    }

    /// Commands the link owns rather than the draft: the watch's recording ack and its ending
    /// result (#6, #7, #24).
    private func handleLinkCommand(_ command: WatchCommand) async -> Bool {
        switch command.action {
        case .recording(let workout):
            recorded(workout)
            return true
        case .endingResult(let workout, let result):
            await applyEndingResult(workout: workout, result: result)
            return true
        default:
            return false
        }
    }

    private func handleFinish(_ command: WatchCommand, workout: String) async {
        guard let model = model() else { return }
        // A duplicate while the first save is in flight only gets a fresh saving snapshot; the
        // command stays unacknowledged until the save has a definitive result (#19).
        if finishing { return }
        if model.draft?.clientRequestID == workout,
           model.draft?.appliedWatchCommands?.contains(command.id) == true {
            _ = ledger.admit(command.id)
            return
        }
        finishing = true
        finishFailedFor = nil
        let outcome = await model.finish(fromWatch: workout)
        finishing = false
        switch outcome {
        case .saved:
            _ = ledger.admit(command.id)
        case .failed:
            finishFailedFor = workout
            _ = ledger.admit(command.id)
        case .ignored:
            _ = ledger.admit(command.id)
        }
    }

    private func isCommittedInDraft(_ id: UUID) -> Bool {
        guard let draft = model()?.draft ?? store.load() else { return false }
        return draft.appliedWatchCommands?.contains(id) == true
    }

    private func applyWithoutModel(_ command: WatchCommand) async {
        guard var draft = store.load() else {
            sync(nil)
            return
        }
        if draft.repairWatchValues() {
            try? store.save(draft)
        }
        if draft.appliedWatchCommands?.contains(command.id) == true {
            _ = ledger.admit(command.id)
            return
        }
        let rest = draft.rest
        let tapped = command.sentAt.map { min($0, now()) } ?? now()
        guard draft.apply(command.action, at: tapped) else { return }
        draft.recordWatchCommand(command.id)
        do {
            try store.save(draft)
        } catch {
            return
        }
        _ = ledger.admit(command.id)
        sync(draft)
        await activity.sync(draft)
        guard draft.rest != rest else { return }
        if let end = draft.rest.endsAt, end > now(), draft.recorder != .watch {
            await notifier.schedule(at: end, title: draft.rest.notificationTitle, body: draft.nextSetName ?? draft.title)
        } else {
            await notifier.cancel()
        }
    }

    private func applyEndingResult(workout: String, result: WatchEndingResult) async {
        let hadEnding = endings.contains { $0.clientRequestID == workout }
        endings.removeAll { $0.clientRequestID == workout }
        switch result {
        case .saved, .discarded:
            fallbacks.removeValue(forKey: workout)
        case .saveFailed:
            if let record = fallbacks[workout], await fallback(record) {
                fallbacks.removeValue(forKey: workout)
            }
        }
        persistPending()
        if finishFailedFor == workout { finishFailedFor = nil }
        if hadEnding {
            sync(model()?.draft ?? store.load())
        }
    }

    private func retryFallbacks() async {
        guard !fallbacks.isEmpty else { return }
        var changed = false
        for (workout, record) in fallbacks where !endings.contains(where: { $0.clientRequestID == workout }) {
            if await fallback(record) {
                fallbacks.removeValue(forKey: workout)
                changed = true
            }
        }
        if changed { persistPending() }
    }

    private func persistPending() {
        store.saveWatchPending(WatchPendingState(endings: endings, fallbacks: fallbacks))
    }

    /// A fresh launch knows nothing yet: the saved draft is what runs until a model takes over.
    private func connected() {
        if state == nil, model() == nil {
            sync(store.load())
        } else {
            push()
        }
        // Only a link that already mirrors this workout may wake the watch automatically; a
        // render/test fixture with a separate mirror must keep its warning until the button.
        if state != nil {
            model()?.watchConnectionBecameAvailable()
        }
        if !fallbacks.isEmpty {
            Task { [weak self] in await self?.retryFallbacks() }
        }
    }

    private func nextRevision() -> Int {
        let millis = Int(now().timeIntervalSince1970 * 1000)
        lastRevision = max(lastRevision + 1, millis)
        return lastRevision
    }

    private func push() {
        guard var context = state else { return }
        if case .workout(var snapshot) = context {
            // Merge only what this link already knows; never call the model closure here, which
            // can outlive a caller that handed over an unowned reference and arrive asynchronously.
            snapshot.applied = mergeApplied(snapshot.applied ?? [], ledger.ids)
            if finishing { snapshot.finishing = true }
            if let failed = finishFailedFor, failed == snapshot.clientRequestID {
                snapshot.finishFailed = true
            }
            snapshot.revision = nextRevision()
            context = .workout(snapshot)
        }
        guard let data = WatchWire.encode(context) else { return }
        channel.deliver(data)
    }
}

extension WorkoutDraft {
    var watchSnapshot: WatchSnapshot {
        let steps = watchSteps
        let running = stopwatch.flatMap { running -> WatchStopwatch? in
            guard let exercise = exercises.first(where: { $0.id == running.exerciseID }) else { return nil }
            return WatchStopwatch(
                target: SetTarget(exercise: running.exerciseID, set: running.setID),
                heading: exercise.name, startedAt: running.startedAt, targetS: running.targetS
            )
        }
        return WatchSnapshot(
            title: title,
            next: steps.first?.set,
            restEndsAt: rest.endsAt,
            setsDone: doneSetCount,
            setsTotal: exercises.reduce(0) { $0 + $1.sets.count },
            clientRequestID: clientRequestID,
            recorder: recorder ?? .phone,
            steps: steps,
            stopwatch: running,
            workSetsDone: doneWorkSetCount
        )
    }

    /// A snapshot lists this many open sets at most, so it stays far below the payload limits.
    static let maxWatchSteps = 60

    /// The open sets in the order "Erledigt" checks them off, each with what it starts.
    private var watchSteps: [WatchSnapshot.Step] {
        var draft = self
        var steps: [WatchSnapshot.Step] = []
        while steps.count < Self.maxWatchSteps, let path = draft.nextOpenPath {
            let set = draft.watchSet(at: path)
            draft.exercises[path.exercise].sets[path.set].done = true
            steps.append(.init(set: set, after: draft.after(path)))
        }
        return steps
    }

    private func watchSet(at path: SetPath) -> WatchSnapshot.NextSet {
        let exercise = exercises[path.exercise]
        let set = exercise.sets[path.set]
        return .init(
            target: SetTarget(exercise: exercise.id, set: set.id),
            heading: nextSetName ?? exercise.name,
            label: exercise.label(of: set),
            reps: set.reps,
            weightKg: set.weightKg,
            warmup: set.isWarmup,
            cardio: set.cardio != nil,
            timed: set.hold != nil,
            targetS: set.targetSeconds
        )
    }

    static let maxWatchReps = SetLimits.reps.upperBound
    static let maxWatchWeightKg = SetLimits.weightKg.upperBound

    static func validWatchValues(reps: Int, weightKg: Double?) -> Bool {
        SetLimits.reps.contains(reps) && (weightKg.map { $0.isFinite && SetLimits.weightKg.contains($0) } ?? true)
    }

    /// Pulls values a restored draft or a snapshot carried outside the Worker's bounds back into
    /// them, so a set saved by an older watch build can still be finished (#11). True if changed.
    @discardableResult
    mutating func repairWatchValues() -> Bool {
        var changed = false
        for exerciseIndex in exercises.indices {
            for setIndex in exercises[exerciseIndex].sets.indices {
                let set = exercises[exerciseIndex].sets[setIndex]
                let reps = SetLimits.reps(set.reps)
                if reps != set.reps {
                    exercises[exerciseIndex].sets[setIndex].reps = reps
                    changed = true
                }
                if let weight = set.weightKg {
                    let repaired: Double? = weight.isFinite ? SetLimits.weightKg(weight) : nil
                    if repaired != weight {
                        exercises[exerciseIndex].sets[setIndex].weightKg = repaired
                        changed = true
                    }
                }
            }
        }
        return changed
    }

    /// Remembers a committed watch command inside the draft, atomically with its edit (#5, #10).
    mutating func recordWatchCommand(_ id: UUID) {
        var commands = appliedWatchCommands ?? []
        guard !commands.contains(id) else { return }
        commands.append(id)
        if commands.count > CommandLedger.capacity { commands.removeFirst(commands.count - CommandLedger.capacity) }
        appliedWatchCommands = commands
    }

    func openSet(_ target: SetTarget) -> DraftSet? {
        exercises.first { $0.id == target.exercise }?.sets.first { $0.id == target.set && !$0.done }
    }

    /// A watch command on the draft alone, for a phone without a live model. Same rules as
    /// `TrainingModel.apply`. False when it changed nothing. "Erledigt" on a time or cardio set
    /// starts its stopwatch at `date` and a second one stops it at `date` (issue #93).
    mutating func apply(_ action: WatchCommand.Action, at date: Date) -> Bool {
        switch action {
        case .complete(let target, let reps, let weightKg):
            guard let set = openSet(target), set.usesStopwatch || Self.validWatchValues(reps: reps, weightKg: weightKg),
                  let path = path(of: target)
            else { return false }
            if set.usesStopwatch {
                guard stopwatch?.setID == target.set else {
                    return startStopwatch(exerciseID: target.exercise, setID: target.set, now: date)
                }
                guard stopStopwatch(now: date) != nil else { return false }
            } else {
                exercises[path.exercise].sets[path.set].reps = SetLimits.reps(reps)
                exercises[path.exercise].sets[path.set].weightKg = weightKg ?? set.weightKg
            }
            exercises[path.exercise].sets[path.set].done = true
            seedNextWeight(after: path)
            startCountdown(after(path), now: date)
            return true
        case .edit(let target, let reps, let weightKg):
            guard let set = openSet(target), !set.usesStopwatch, Self.validWatchValues(reps: reps, weightKg: weightKg),
                  let path = path(of: target)
            else { return false }
            exercises[path.exercise].sets[path.set].reps = SetLimits.reps(reps)
            exercises[path.exercise].sets[path.set].weightKg = weightKg ?? set.weightKg
            return true
        case .skipRest:
            guard rest.skippable(by: date) else { return false }
            rest.skip()
            return true
        case .finish, .recording, .endingResult:
            // Saving needs the model's finish path (POST, plan, Health); `receive` keeps it for one.
            return false
        }
    }

    fileprivate func path(of target: SetTarget) -> SetPath? {
        guard let exercise = exercises.firstIndex(where: { $0.id == target.exercise }),
              let set = exercises[exercise].sets.firstIndex(where: { $0.id == target.set })
        else { return nil }
        return SetPath(exercise: exercise, set: set)
    }
}

extension RestTimer {
    /// A skip tapped at `date` ends this countdown only if it was running then; a replayed skip
    /// leaves a newer one alone.
    func skippable(by date: Date) -> Bool {
        guard let endsAt else { return false }
        return endsAt.addingTimeInterval(-total) <= date
    }

    var notificationTitle: String {
        isInterval ? String(localized: "Ausdauer vorbei") : String(localized: "Pause vorbei")
    }
}

extension TrainingModel {
    /// Applies one watch command atomically into the live draft and persists its command id with
    /// the edit. Values and completion land in one update; nothing is acknowledged before that
    /// update has committed (#10). Mirrors the phone's seeding on completion (#14).
    func applyWatch(_ action: WatchCommand.Action, commandID: UUID, at date: Date?) async -> WatchApplyOutcome {
        let tapped = date ?? now()
        switch action {
        case .complete(let target, let reps, let weightKg):
            guard var current = draft, let set = current.openSet(target) else { return .ignored }
            if current.appliedWatchCommands?.contains(commandID) == true { return .alreadyApplied }
            guard let path = current.path(of: target) else { return .ignored }
            if set.usesStopwatch {
                if current.stopwatch?.setID == target.set {
                    guard current.stopStopwatch(now: tapped) != nil else { return .ignored }
                    current.exercises[path.exercise].sets[path.set].done = true
                    current.seedNextWeight(after: path)
                    let after = current.after(path)
                    current.startCountdown(after, now: tapped)
                    current.recordWatchCommand(commandID)
                    update(current)
                    await notifier.cancel()
                    await scheduleRestCue(after, in: current, at: tapped, path: path)
                    return .committed
                }
                guard current.startStopwatch(exerciseID: target.exercise, setID: target.set, now: tapped) else { return .ignored }
                current.recordWatchCommand(commandID)
                update(current)
                await notifier.cancel()
                let name = current.exercises.first { $0.id == target.exercise }?.name ?? current.title
                if let targetAt = current.stopwatch?.targetAt, targetAt > tapped, current.recorder != .watch {
                    await notifier.schedule(at: targetAt, title: String(localized: "Zeit erreicht"), body: name)
                }
                return .committed
            }
            guard WorkoutDraft.validWatchValues(reps: reps, weightKg: weightKg) else { return .ignored }
            current.exercises[path.exercise].sets[path.set].reps = SetLimits.reps(reps)
            current.exercises[path.exercise].sets[path.set].weightKg = weightKg ?? set.weightKg
            current.exercises[path.exercise].sets[path.set].done = true
            current.seedNextWeight(after: path)
            let after = current.after(path)
            current.startCountdown(after, now: tapped)
            current.recordWatchCommand(commandID)
            update(current)
            await scheduleRestCue(after, in: current, at: tapped, path: path)
            return .committed
        case .edit(let target, let reps, let weightKg):
            guard var current = draft, let set = current.openSet(target), !set.usesStopwatch,
                  WorkoutDraft.validWatchValues(reps: reps, weightKg: weightKg), let path = current.path(of: target)
            else { return .ignored }
            if current.appliedWatchCommands?.contains(commandID) == true { return .alreadyApplied }
            current.exercises[path.exercise].sets[path.set].reps = SetLimits.reps(reps)
            current.exercises[path.exercise].sets[path.set].weightKg = weightKg ?? set.weightKg
            current.recordWatchCommand(commandID)
            update(current)
            return .committed
        case .skipRest:
            guard var current = draft, current.rest.skippable(by: tapped) else { return .ignored }
            if current.appliedWatchCommands?.contains(commandID) == true { return .alreadyApplied }
            current.rest.skip()
            current.recordWatchCommand(commandID)
            update(current)
            await notifier.cancel()
            return .committed
        case .finish, .recording, .endingResult:
            return .ignored
        }
    }

    /// The rest cue `toggleSet` plays after checking a set off, including the watch's haptic
    /// split (ADR-014).
    private func scheduleRestCue(_ after: AfterSet, in current: WorkoutDraft, at date: Date, path: SetPath) async {
        let next = current.nextSetName ?? current.exercises[path.exercise].name
        if after == .next {
            await notifier.cancel()
            announce(String(localized: "Weiter mit \(next)"))
        } else if let end = current.rest.endsAt, end > date, current.recorder != .watch {
            await notifier.schedule(at: end, title: current.rest.notificationTitle, body: next)
        }
    }

    /// The phone-side Health export for a watch-recorded workout whose watch save failed (#7).
    /// Uses the same client request id, so a retry replaces rather than duplicates.
    func watchHealthFallback(_ record: WatchFallbackRecord) async -> Bool {
        guard health.isConnected(.workouts) else { return true }
        guard record.end > record.start else { return true }
        return await health.exportStrength(start: record.start, end: record.end, syncIdentifier: record.workout)
    }

    /// Compatibility entry point: applies an action with a fresh command id, like a tap without
    /// the watch's outbox wrapper.
    func apply(_ action: WatchCommand.Action, at date: Date?) async {
        switch action {
        case .finish(let workout):
            _ = await finish(fromWatch: workout)
        case .recording, .endingResult:
            break
        case .complete, .edit, .skipRest:
            _ = await applyWatch(action, commandID: UUID(), at: date)
        }
    }
}
