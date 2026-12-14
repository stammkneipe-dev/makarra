import Foundation

/// Warm-up and rest edits of the live workout (ADR-009). The training model only applies them, so
/// each rule is checked on a plain draft.
extension WorkoutDraft {
    /// The work weight a ramp builds up to: the first open work set's weight.
    func workingWeight(of exercise: DraftExercise) -> Double? {
        exercise.sets.first { !$0.done && !$0.isWarmup && $0.cardio == nil }?.weightKg
    }

    /// Replaces the open warm-ups of a strength exercise with the ramp to its work weight. Done
    /// warm-ups stay. False when there is nothing to suggest.
    @discardableResult
    mutating func suggestWarmups(exerciseID: UUID) -> Bool {
        guard let index = exercises.firstIndex(where: { $0.id == exerciseID }), !exercises[index].isCardio, !exercises[index].isTimed
        else { return false }
        let ramp = WarmupRamp.sets(workingKg: workingWeight(of: exercises[index]))
        guard !ramp.isEmpty else { return false }
        let sets = exercises[index].sets
        let doneWarmups = sets.filter { $0.isWarmup && $0.done }
        let work = sets.filter { !$0.isWarmup }
        exercises[index].sets = doneWarmups + ramp.map(Self.warmup) + work
        return true
    }

    /// Prepends the ramp to every strength exercise that has no warm-ups but a known weight. A time
    /// exercise gets none: its ramp is a shorter hold, added by hand.
    mutating func suggestMissingWarmups() {
        for exercise in exercises where !exercise.isCardio && !exercise.isTimed && !exercise.sets.contains(where: \.isWarmup) {
            suggestWarmups(exerciseID: exercise.id)
        }
    }

    /// Adds an empty-bar warm-up after the last warm-up, or copies the last one. A time exercise
    /// warms up with a hold of half the first work set's.
    mutating func addWarmupSet(exerciseID: UUID) {
        guard let index = exercises.firstIndex(where: { $0.id == exerciseID }), !exercises[index].isCardio else { return }
        let sets = exercises[index].sets
        let last = sets.last(where: \.isWarmup)
        if exercises[index].isTimed {
            let work = sets.first { !$0.isWarmup }?.hold ?? HoldFormat.starter
            var warmup = DraftSet.holdStarter(restSeconds: WarmupRamp.restSeconds)
            warmup.hold = last?.hold ?? max(HoldFormat.step, work / 2)
            warmup.warmup = true
            let position = sets.lastIndex(where: \.isWarmup).map { $0 + 1 } ?? 0
            exercises[index].sets.insert(warmup, at: position)
            return
        }
        let step = WarmupRamp.Step(reps: last?.reps ?? 10, weightKg: last?.weightKg ?? WarmupRamp.barKg)
        let position = sets.lastIndex(where: \.isWarmup).map { $0 + 1 } ?? 0
        exercises[index].sets.insert(Self.warmup(step), at: position)
    }

    /// Turns a strength set into a warm-up or back, and moves it to the end of its new group.
    mutating func toggleWarmup(exerciseID: UUID, setID: UUID) {
        guard let index = exercises.firstIndex(where: { $0.id == exerciseID }),
              let setIndex = exercises[index].sets.firstIndex(where: { $0.id == setID }),
              exercises[index].sets[setIndex].cardio == nil
        else { return }
        var set = exercises[index].sets.remove(at: setIndex)
        set.warmup = set.isWarmup ? nil : true
        let sets = exercises[index].sets
        let position = sets.lastIndex(where: \.isWarmup).map { $0 + 1 } ?? 0
        exercises[index].sets.insert(set, at: position)
    }

    /// The rest of the open work sets of a strength exercise; done sets and warm-ups keep theirs.
    mutating func setRest(_ seconds: Int, exerciseID: UUID) {
        guard let index = exercises.firstIndex(where: { $0.id == exerciseID }), !exercises[index].isCardio else { return }
        for setIndex in exercises[index].sets.indices where !exercises[index].sets[setIndex].done && !exercises[index].sets[setIndex].isWarmup {
            exercises[index].sets[setIndex].restSeconds = seconds
        }
    }

    /// The rest the next open work set brings, for the "Pause ändern" sheet.
    func restSeconds(of exercise: DraftExercise) -> Int {
        exercise.sets.first { !$0.done && !$0.isWarmup }?.restSeconds ?? exercise.sets.last?.restSeconds ?? WorkoutDraft.defaultRestSeconds
    }

    /// Swaps the live exercise for a similar one (issue #276). Only this draft changes: with no set
    /// done the entry is replaced in place; otherwise the done sets stay with the original entry and
    /// the open sets with their targets move to a new entry right after it, same superset number.
    /// A running stopwatch follows its set. False for an unknown id, the same exercise, or nothing open.
    @discardableResult
    mutating func swapExercise(exerciseID: UUID, to exercise: Exercise) -> Bool {
        guard let index = exercises.firstIndex(where: { $0.id == exerciseID }),
              exercises[index].exerciseID != exercise.id
        else { return false }
        let original = exercises[index]
        let open = original.sets.filter { !$0.done }
        guard !open.isEmpty else { return false }
        if original.sets.allSatisfy({ !$0.done }) {
            exercises[index] = original.replacing(with: exercise)
            return true
        }
        let moved = DraftExercise(
            id: UUID(), exerciseID: exercise.id, name: exercise.displayName, notes: original.notes,
            sets: open, superset: original.superset, replacesExerciseID: original.exerciseID
        )
        exercises[index].sets = original.sets.filter(\.done)
        exercises.insert(moved, at: index + 1)
        if let running = stopwatch, open.contains(where: { $0.id == running.setID }) {
            stopwatch = Stopwatch(
                exerciseID: moved.id, setID: running.setID, startedAt: running.startedAt,
                targetS: running.targetS, cued: running.cued
            )
        }
        return true
    }

    private static func warmup(_ step: WarmupRamp.Step) -> DraftSet {
        DraftSet(id: UUID(), reps: step.reps, weightKg: step.weightKg, restSeconds: WarmupRamp.restSeconds, done: false, warmup: true)
    }
}

extension WorkoutDraft.DraftExercise {
    var isCardio: Bool { sets.contains { $0.cardio != nil } }
    /// A time exercise (ADR-016): its sets hold seconds.
    var isTimed: Bool { sets.contains { $0.hold != nil } }

    /// The same entry under another exercise's identity, its sets and superset kept (issue #276).
    func replacing(with exercise: Exercise) -> Self {
        WorkoutDraft.DraftExercise(
            id: id, exerciseID: exercise.id, name: exercise.displayName, notes: notes,
            sets: sets, superset: superset, replacesExerciseID: replacesExerciseID
        )
    }

    /// "Aufwärmen 1" for a warm-up, "Satz 1" for the first work set, both counted by position.
    func label(of set: WorkoutDraft.DraftSet) -> String {
        let group = sets.filter { $0.isWarmup == set.isWarmup }
        let number = (group.firstIndex { $0.id == set.id } ?? 0) + 1
        return set.isWarmup ? String(localized: "Aufwärmen \(number)") : String(localized: "Satz \(number)")
    }
}
