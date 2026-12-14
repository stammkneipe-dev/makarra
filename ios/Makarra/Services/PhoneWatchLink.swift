import Foundation

/// Mirrors the workout draft to the watch. A nil draft shows the watch's start-on-phone screen.
@MainActor
protocol WatchMirror {
    func sync(_ draft: WorkoutDraft?)
    /// Tells a recording watch to save (after the server took the workout) or to discard it.
    func end(_ ending: WatchEnding)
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
    private var ledger = CommandLedger()
    /// The watch version of the newest command batch; nil until a watch sent one this launch.
    private(set) var lastWatchVersion: String?
    /// Nil until a model or the saved draft said what runs: pushing a guess would clear the watch.
    private var state: WatchContext?
    /// Repeated in every later context: the application context keeps only the newest one, and a
    /// watch out of reach must still learn how its workout ended.
    private var ending: WatchEnding?
    /// A finish from the watch is saving; a duplicate arriving meanwhile is confirmed, and the
    /// watch keeps showing the save until `.saved`.
    private var finishing = false

    init(
        channel: any WatchChannel,
        model: @escaping @MainActor () -> TrainingModel? = { LiveTraining.model },
        store: any DraftStore = FileDraftStore(),
        activity: any RestActivityController = SystemRestActivity(),
        notifier: any RestNotifier = SystemRestNotifier(),
        now: @escaping @Sendable () -> Date = { Date() }
    ) {
        self.channel = channel
        self.model = model
        self.store = store
        self.activity = activity
        self.notifier = notifier
        self.now = now
        channel.onReceive = { [weak self] data in
            Task { await self?.receive(data) }
        }
        channel.onConnect = { [weak self] in self?.connected() }
    }

    func sync(_ draft: WorkoutDraft?) {
        guard let draft else {
            state = ending.map(WatchContext.ended) ?? .idle
            return push()
        }
        var snapshot = draft.watchSnapshot
        snapshot.ended = ending
        state = .workout(snapshot)
        push()
    }

    func end(_ ending: WatchEnding) {
        self.ending = ending
        state = .ended(ending)
        push()
    }

    /// Applies each new command of the watch's batch once, in order, then confirms them all in a
    /// snapshot. Unknown or repeated commands change nothing. Without a live model, after a cold
    /// background launch with the phone locked, the saved draft takes them. Each command changes
    /// the draft before its first suspension, so a batch arriving meanwhile cannot reorder them.
    func receive(_ data: Data) async {
        guard let commands = WatchWire.commands(from: data) else { return }
        if let version = commands.compactMap(\.appVersion).last { lastWatchVersion = version }
        if state == nil, model() == nil { sync(store.load()) }
        for command in commands {
            // A finish needs the model; unconfirmed, the watch sends it again once one runs.
            if case .finish = command.action, model() == nil { continue }
            guard ledger.admit(command.id) else { continue }
            await apply(command)
        }
        // Confirms every command, also one that changed nothing or arrived twice: the watch
        // resends until it sees the confirmation.
        push()
    }

    private func apply(_ command: WatchCommand) async {
        // A replayed tap counts from when it happened, never from the future. A 2b watch sends no
        // tap time; the command then counts from its arrival.
        let tapped = command.sentAt.map { min($0, now()) }
        if let model = model() {
            guard case .finish = command.action else { return await model.apply(command.action, at: tapped) }
            finishing = true
            defer { finishing = false }
            return await model.apply(command.action, at: tapped)
        }
        guard var draft = store.load() else { return sync(nil) }
        let rest = draft.rest
        guard draft.apply(command.action, at: tapped ?? now()) else { return }
        // No model to show a warning; the next edit in the app writes the draft again.
        try? store.save(draft)
        sync(draft)
        await activity.sync(draft)
        guard draft.rest != rest else { return }
        if let end = draft.rest.endsAt, end > now(), draft.recorder != .watch {
            await notifier.schedule(at: end, title: draft.rest.notificationTitle, body: draft.nextSetName ?? draft.title)
        } else {
            await notifier.cancel()
        }
    }

    /// A fresh launch knows nothing yet: the saved draft is what runs until a model takes over.
    private func connected() {
        guard state != nil || model() != nil else { return sync(store.load()) }
        push()
    }

    private func push() {
        guard var context = state else { return }
        if case .workout(var snapshot) = context {
            snapshot.applied = ledger.ids
            if finishing { snapshot.finishing = true }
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

    static let maxWatchReps = 999
    static let maxWatchWeightKg = 1000.0

    static func validWatchValues(reps: Int, weightKg: Double?) -> Bool {
        (0...maxWatchReps).contains(reps) && (weightKg.map { $0.isFinite && (0...maxWatchWeightKg).contains($0) } ?? true)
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
                exercises[path.exercise].sets[path.set].reps = reps
                exercises[path.exercise].sets[path.set].weightKg = weightKg
            }
            exercises[path.exercise].sets[path.set].done = true
            startCountdown(after(path), now: date)
            return true
        case .edit(let target, let reps, let weightKg):
            guard let set = openSet(target), !set.usesStopwatch, Self.validWatchValues(reps: reps, weightKg: weightKg),
                  let path = path(of: target)
            else { return false }
            exercises[path.exercise].sets[path.set].reps = reps
            exercises[path.exercise].sets[path.set].weightKg = weightKg
            return true
        case .skipRest:
            guard rest.skippable(by: date) else { return false }
            rest.skip()
            return true
        case .finish:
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
    /// A watch command, applied like the matching taps in the live workout. A complete starts its
    /// countdown at `date`, when it was tapped on the watch; nil means now. On a time or cardio
    /// set it is Start, then Stopp, each at its tap, so a replayed Stopp keeps the seconds the
    /// watch measured (issue #93).
    func apply(_ action: WatchCommand.Action, at date: Date?) async {
        switch action {
        case .complete(let target, let reps, let weightKg):
            guard let set = draft?.openSet(target) else { return }
            if set.usesStopwatch {
                if draft?.stopwatch?.setID == target.set {
                    await stopStopwatch(at: date)
                } else {
                    await startStopwatch(exerciseID: target.exercise, setID: target.set, at: date)
                }
                return
            }
            guard WorkoutDraft.validWatchValues(reps: reps, weightKg: weightKg) else { return }
            setValues(target, reps: reps, weightKg: weightKg)
            await toggleSet(exerciseID: target.exercise, setID: target.set, at: date)
        case .edit(let target, let reps, let weightKg):
            guard let set = draft?.openSet(target), !set.usesStopwatch, WorkoutDraft.validWatchValues(reps: reps, weightKg: weightKg) else { return }
            setValues(target, reps: reps, weightKg: weightKg)
        case .skipRest:
            guard let rest = draft?.rest, date.map(rest.skippable) ?? true else { return }
            await skipRest()
        case .finish(let workout):
            await finish(fromWatch: workout)
        }
    }

    private func setValues(_ target: SetTarget, reps: Int, weightKg: Double?) {
        edit { draft in
            guard let path = draft.path(of: target) else { return }
            draft.exercises[path.exercise].sets[path.set].reps = reps
            draft.exercises[path.exercise].sets[path.set].weightKg = weightKg
        }
    }
}
