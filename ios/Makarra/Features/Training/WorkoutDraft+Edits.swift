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
        let room = max(0, Self.maxWarmupSets - doneWarmups.count)
        guard room > 0 else { return false }
        exercises[index].sets = doneWarmups + ramp.prefix(room).map(Self.warmup) + work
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
        guard canAddWarmupSet(exerciseID: exerciseID), let index = exercises.firstIndex(where: { $0.id == exerciseID }), !exercises[index].isCardio else { return }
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
    /// Refused when the target group is already at the Worker's cap (#23).
    mutating func toggleWarmup(exerciseID: UUID, setID: UUID) {
        guard let index = exercises.firstIndex(where: { $0.id == exerciseID }),
              let setIndex = exercises[index].sets.firstIndex(where: { $0.id == setID }),
              exercises[index].sets[setIndex].cardio == nil
        else { return }
        let becomingWarmup = !exercises[index].sets[setIndex].isWarmup
        let currentSets = exercises[index].sets
        if becomingWarmup, currentSets.filter(\.isWarmup).count >= Self.maxWarmupSets { return }
        if !becomingWarmup, currentSets.filter({ !$0.isWarmup }).count >= Self.maxWorkSets { return }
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

    /// Swaps the live exercise for a similar one (issue #276). Only this draft changes and only
    /// within the same `ExerciseMode`; bike never swaps. With no set done the entry is replaced in
    /// place. Otherwise the done sets stay with the original entry, which leaves its superset (the
    /// server allows four adjacent members), and the open sets move to a new entry that keeps the
    /// number. A running stopwatch follows its set; swapping back merges and clears the marker.
    @discardableResult
    mutating func swapExercise<Row: ExerciseRow>(exerciseID: UUID, to exercise: Row) -> Bool {
        guard let index = exercises.firstIndex(where: { $0.id == exerciseID }),
              exercises[index].exerciseID != exercise.id,
              exercise.mode == exercises[index].mode,
              exercise.mode != .bike,
              exercises[index].sets.contains(where: { !$0.done })
        else { return false }
        let original = exercises[index]
        if original.replacesExerciseID == exercise.id {
            if mergeBack(at: index, to: exercise) { return true }
        }
        let open = original.sets.filter { !$0.done }.map(clearingCarriedWeight)
        if original.sets.allSatisfy({ !$0.done }) {
            exercises[index] = original.replacing(with: exercise)
            return true
        }
        // Splitting done and open sets makes one more logged entry; the Worker allows 50 (#23).
        let loggedCount = exercises.filter { $0.sets.contains(where: \.done) }.count
        guard loggedCount < Self.maxLoggedExercises else { return false }
        let moved = DraftExercise(
            id: UUID(), exerciseID: exercise.id, name: exercise.displayName, notes: original.notes,
            sets: open, equipmentRaw: exercise.equipmentRaw, superset: original.superset,
            roundOffset: (original.roundOffset ?? 0) + original.sets.filter { $0.done && !$0.isWarmup }.count,
            replacesExerciseID: original.exerciseID
        )
        let done = DraftExercise(
            id: original.id, exerciseID: original.exerciseID, name: original.name,
            notes: original.notes, sets: original.sets.filter(\.done), equipmentRaw: original.equipmentRaw, superset: nil,
            roundOffset: original.roundOffset, replacesExerciseID: original.replacesExerciseID
        )
        let first = groupStart(of: index)
        exercises.remove(at: index)
        exercises.insert(done, at: first)
        exercises.insert(moved, at: index + 1)
        if let running = stopwatch, open.contains(where: { $0.id == running.setID }) {
            stopwatch = Stopwatch(
                exerciseID: moved.id, setID: running.setID, startedAt: running.startedAt,
                targetS: running.targetS, cued: running.cued
            )
        }
        return true
    }

    /// The index of the first member of the superset run around `index`, or `index` itself.
    private func groupStart(of index: Int) -> Int {
        let number = exercises[index].superset
        guard number != nil else { return index }
        var first = index
        while first > 0, exercises[first - 1].superset == number { first -= 1 }
        return first
    }

    /// Puts the open sets of the entry at `index` back into its done original, done sets in front,
    /// and leaves the merged entry in the moved entry's slot, so the original round order comes back
    /// (issue #298). The marker and the new exercise's equipment come along. The group keeps its
    /// order and size.
    @discardableResult
    private mutating func mergeBack<Row: ExerciseRow>(at index: Int, to exercise: Row) -> Bool {
        let original = exercises[index]
        let target = (0..<index).last { exercises[$0].exerciseID == original.replacesExerciseID && exercises[$0].sets.allSatisfy(\.done) }
        guard let target else { return false }
        let done = exercises[target]
        let merged = DraftExercise(
            id: done.id, exerciseID: done.exerciseID, name: done.name, notes: done.notes,
            sets: done.sets + original.sets.map(clearingCarriedWeight), equipmentRaw: exercise.equipmentRaw,
            superset: original.superset ?? done.superset, roundOffset: done.roundOffset, replacesExerciseID: nil
        )
        exercises.remove(at: target)
        exercises[index - 1] = merged
        if let running = stopwatch, original.sets.contains(where: { $0.id == running.setID }) {
            stopwatch = Stopwatch(
                exerciseID: merged.id, setID: running.setID, startedAt: running.startedAt,
                targetS: running.targetS, cued: running.cued
            )
        }
        return true
    }

    private static func warmup(_ step: WarmupRamp.Step) -> DraftSet {
        DraftSet(id: UUID(), reps: step.reps, weightKg: step.weightKg, restSeconds: WarmupRamp.restSeconds, done: false, warmup: true)
    }
}

/// The new exercise starts without the old exercise's carried weight; done sets keep theirs.
private func clearingCarriedWeight(_ set: WorkoutDraft.DraftSet) -> WorkoutDraft.DraftSet {
    guard !set.done else { return set }
    var cleared = set
    cleared.weightKg = nil
    return cleared
}

extension WorkoutDraft.DraftExercise {
    var isCardio: Bool { sets.contains { $0.cardio != nil } }
    /// A time exercise (ADR-016): its sets hold seconds.
    var isTimed: Bool { sets.contains { $0.hold != nil } }

    /// The same entry under another exercise's identity, its sets and superset kept (issue #276).
    /// The replaced marker goes when the entry returns to the exercise it replaced.
    func replacing<Row: ExerciseRow>(with exercise: Row) -> Self {
        WorkoutDraft.DraftExercise(
            id: id, exerciseID: exercise.id, name: exercise.displayName, notes: notes,
            sets: sets.map(clearingCarriedWeight), equipmentRaw: exercise.equipmentRaw, superset: superset,
            roundOffset: roundOffset, replacesExerciseID: replacesExerciseID == exercise.id ? nil : replacesExerciseID
        )
    }

    /// "Aufwärmen 1" for a warm-up, "Satz 1" for the first work set, both counted by position.
    func label(of set: WorkoutDraft.DraftSet) -> String {
        let group = sets.filter { $0.isWarmup == set.isWarmup }
        let number = (group.firstIndex { $0.id == set.id } ?? 0) + 1
        return set.isWarmup ? String(localized: "Aufwärmen \(number)") : String(localized: "Satz \(number)")
    }
}

/// What a set of an exercise carries (issue #276). A swap only pairs the same mode, so the posted
/// session stays valid: reps for a strength exercise, a hold for a time one, an interval for cardio.
/// Bike is never a swap target: a bike exercise is a workout of its own.
enum ExerciseMode: Equatable {
    case reps
    case time
    case cardio
    case bike
}

extension ExerciseRow {
    var mode: ExerciseMode {
        if kind == .bike { return .bike }
        if kind == .cardio { return .cardio }
        return measure == .time ? .time : .reps
    }
}

extension WorkoutDraft.DraftExercise {
    /// The mode of the sets actually in the entry; a cardio set or a hold decides.
    var mode: ExerciseMode {
        if sets.contains(where: { $0.cardio != nil }) { return .cardio }
        if sets.contains(where: { $0.hold != nil }) { return .time }
        return .reps
    }
}
