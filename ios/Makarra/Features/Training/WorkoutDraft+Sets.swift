import Foundation

/// Gym-speed set edits of the live workout (#125): prefilled weights, a work set added mid-session,
/// "Wie Satz davor", and the next set seeded from the one just done. Each rule works on a plain draft.
extension WorkoutDraft {
    /// The exercises a progression hint may fill: strength by reps, with no work weight entered yet.
    var exercisesNeedingWeight: [DraftExercise] {
        exercises.filter { exercise in
            let work = exercise.sets.filter { !$0.isWarmup }
            return !exercise.isCardio && !exercise.isTimed && !work.isEmpty && work.allSatisfy { !$0.done && $0.weightKg == nil }
        }
    }

    /// Writes `weightKg` into the open work sets without a weight. A weight typed meanwhile wins,
    /// and a hint of 0 kg (bodyweight history) fills nothing.
    mutating func prefill(exerciseID: UUID, weightKg: Double) {
        guard weightKg > 0, WeightInput.range.contains(weightKg),
              let index = exercises.firstIndex(where: { $0.id == exerciseID })
        else { return }
        for setIndex in exercises[index].sets.indices {
            let set = exercises[index].sets[setIndex]
            if !set.done, !set.isWarmup, set.cardio == nil, set.weightKg == nil {
                exercises[index].sets[setIndex].weightKg = weightKg
            }
        }
    }

    /// Whether a work set may be added: the Worker accepts at most 100 work sets per exercise (#23).
    func canAddWorkSet(exerciseID: UUID) -> Bool {
        guard let exercise = exercises.first(where: { $0.id == exerciseID }), !exercise.isCardio else { return false }
        return exercise.sets.filter { !$0.isWarmup }.count < Self.maxWorkSets
    }

    /// Whether a warm-up may be added: the Worker accepts at most 10 warm-ups per exercise (#23).
    func canAddWarmupSet(exerciseID: UUID) -> Bool {
        guard let exercise = exercises.first(where: { $0.id == exerciseID }) else { return false }
        return exercise.sets.filter(\.isWarmup).count < Self.maxWarmupSets
    }

    /// Appends an open work set copied from the last work set: reps, weight, rest, and a time
    /// set's seconds. A cardio exercise gets none.
    mutating func addWorkSet(exerciseID: UUID) {
        guard canAddWorkSet(exerciseID: exerciseID), let index = exercises.firstIndex(where: { $0.id == exerciseID }) else { return }
        let last = exercises[index].sets.last { !$0.isWarmup }
        let rest = last?.restSeconds ?? Self.defaultRestSeconds
        var next = exercises[index].isTimed
            ? DraftSet.holdStarter(restSeconds: rest)
            : DraftSet(id: UUID(), reps: last?.reps ?? 8, weightKg: nil, restSeconds: rest, done: false)
        next.weightKg = last?.weightKg
        if let hold = last?.hold { next.hold = hold }
        exercises[index].sets.append(next)
    }

    /// The work set before `setID` in its exercise; nil for the first work set and for a warm-up.
    func previousWorkSet(exerciseID: UUID, setID: UUID) -> DraftSet? {
        guard let exercise = exercises.first(where: { $0.id == exerciseID }) else { return nil }
        let work = exercise.sets.filter { !$0.isWarmup && $0.cardio == nil }
        guard let position = work.firstIndex(where: { $0.id == setID }), position > 0 else { return nil }
        return work[position - 1]
    }

    /// True when "Wie Satz davor" would change this open set: a work set before it differs in reps or weight.
    func canCopyPrevious(exerciseID: UUID, setID: UUID) -> Bool {
        guard let set = exercises.first(where: { $0.id == exerciseID })?.sets.first(where: { $0.id == setID }), !set.done,
              let previous = previousWorkSet(exerciseID: exerciseID, setID: setID)
        else { return false }
        return previous.reps != set.reps || previous.weightKg != set.weightKg
    }

    /// True while the set behind `selection` exists and is not checked off, so the adjuster may edit it.
    func isOpen(_ selection: SetValueSelection) -> Bool {
        exercises.first { $0.id == selection.exerciseID }?.sets.contains { $0.id == selection.setID && !$0.done } == true
    }

    func shouldCloseAdjuster(_ selection: SetValueSelection, after previous: WorkoutDraft) -> Bool {
        guard let set = exercises.first(where: { $0.id == selection.exerciseID })?.sets.first(where: { $0.id == selection.setID }) else { return true }
        return set.done && previous.isOpen(selection)
    }

    /// "Wie Satz davor": reps and weight of the previous work set into this open one.
    mutating func copyPrevious(exerciseID: UUID, setID: UUID) {
        guard let previous = previousWorkSet(exerciseID: exerciseID, setID: setID),
              let index = exercises.firstIndex(where: { $0.id == exerciseID }),
              let setIndex = exercises[index].sets.firstIndex(where: { $0.id == setID }),
              !exercises[index].sets[setIndex].done
        else { return }
        exercises[index].sets[setIndex].reps = previous.reps
        exercises[index].sets[setIndex].weightKg = previous.weightKg
    }

    /// After a work set is checked off, the next open work set of the same exercise without a
    /// weight takes its weight, so 3 × 8 at one load needs one entry.
    mutating func seedNextWeight(after path: SetPath) {
        guard exercises.indices.contains(path.exercise), exercises[path.exercise].sets.indices.contains(path.set) else { return }
        let sets = exercises[path.exercise].sets
        let done = sets[path.set]
        guard done.done, !done.isWarmup, done.cardio == nil, let weight = done.weightKg else { return }
        guard let next = sets.indices.first(where: { $0 > path.set && !sets[$0].isWarmup && sets[$0].cardio == nil && !sets[$0].done }),
              sets[next].weightKg == nil
        else { return }
        exercises[path.exercise].sets[next].weightKg = weight
    }
}
