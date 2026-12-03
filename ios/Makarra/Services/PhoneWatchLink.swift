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
    private var ledger = CommandLedger()
    private var last: WatchContext = .idle
    /// Repeated in every later context: the application context keeps only the newest one, and a
    /// watch out of reach must still learn how its workout ended.
    private var ending: WatchEnding?

    init(channel: any WatchChannel, model: @escaping @MainActor () -> TrainingModel? = { LiveTraining.model }) {
        self.channel = channel
        self.model = model
        channel.onReceive = { [weak self] data in
            Task { await self?.receive(data) }
        }
        channel.onActivate = { [weak self] in self?.push() }
    }

    func sync(_ draft: WorkoutDraft?) {
        guard let draft else {
            last = ending.map(WatchContext.ended) ?? .idle
            return push()
        }
        var snapshot = draft.watchSnapshot
        snapshot.ended = ending
        last = .workout(snapshot)
        push()
    }

    func end(_ ending: WatchEnding) {
        self.ending = ending
        last = .ended(ending)
        push()
    }

    /// Unknown or repeated commands are dropped. Without a live model, after a cold background
    /// launch, the command is dropped too; the watch keeps showing the last snapshot.
    func receive(_ data: Data) async {
        guard let command = WatchWire.decode(WatchCommand.self, from: data), ledger.admit(command.id), let model = model() else { return }
        await model.apply(command)
    }

    private func push() {
        guard let data = WatchWire.encode(last) else { return }
        channel.deliver(data)
    }
}

extension WorkoutDraft {
    var watchSnapshot: WatchSnapshot {
        let next = nextOpenPath.map { path -> WatchSnapshot.NextSet in
            let exercise = exercises[path.exercise]
            let set = exercise.sets[path.set]
            return .init(
                target: SetTarget(exercise: exercise.id, set: set.id),
                heading: nextSetName ?? exercise.name,
                label: exercise.label(of: set),
                reps: set.reps,
                weightKg: set.weightKg,
                warmup: set.isWarmup,
                cardio: set.cardio != nil
            )
        }
        return WatchSnapshot(
            title: title,
            next: next,
            restEndsAt: rest.endsAt,
            setsDone: doneSetCount,
            setsTotal: exercises.reduce(0) { $0 + $1.sets.count },
            clientRequestID: clientRequestID,
            recorder: recorder ?? .phone
        )
    }
}

extension TrainingModel {
    /// A watch command, applied like the matching taps in the live workout.
    func apply(_ command: WatchCommand) async {
        switch command.action {
        case .complete(let target, let reps, let weightKg):
            guard let set = openSet(target) else { return }
            if set.cardio == nil {
                guard Self.valid(reps: reps, weightKg: weightKg) else { return }
                setValues(target, reps: reps, weightKg: weightKg)
            }
            await toggleSet(exerciseID: target.exercise, setID: target.set)
        case .edit(let target, let reps, let weightKg):
            guard let set = openSet(target), set.cardio == nil, Self.valid(reps: reps, weightKg: weightKg) else { return }
            setValues(target, reps: reps, weightKg: weightKg)
        case .skipRest:
            await skipRest()
        }
    }

    static let maxWatchReps = 999
    static let maxWatchWeightKg = 1000.0

    private static func valid(reps: Int, weightKg: Double?) -> Bool {
        (0...maxWatchReps).contains(reps) && (weightKg.map { $0.isFinite && (0...maxWatchWeightKg).contains($0) } ?? true)
    }

    private func openSet(_ target: SetTarget) -> WorkoutDraft.DraftSet? {
        draft?.exercises.first { $0.id == target.exercise }?.sets.first { $0.id == target.set && !$0.done }
    }

    private func setValues(_ target: SetTarget, reps: Int, weightKg: Double?) {
        edit { draft in
            guard let exercise = draft.exercises.firstIndex(where: { $0.id == target.exercise }),
                  let set = draft.exercises[exercise].sets.firstIndex(where: { $0.id == target.set })
            else { return }
            draft.exercises[exercise].sets[set].reps = reps
            draft.exercises[exercise].sets[set].weightKg = weightKg
        }
    }
}
