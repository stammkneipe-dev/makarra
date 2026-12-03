import Foundation
import Testing
@testable import Makarra

private func work(_ done: Bool = false, rest: Int = 90) -> FlowSet {
    FlowSet(done: done, warmup: false, cardio: false, restSeconds: rest)
}

private func warm(_ done: Bool = false) -> FlowSet {
    FlowSet(done: done, warmup: true, cardio: false, restSeconds: 60)
}

private func lift(_ superset: Int?, _ sets: [FlowSet]) -> FlowExercise {
    FlowExercise(superset: superset, strength: true, sets: sets)
}

private let rower = FlowExercise(superset: 1, strength: false, sets: [FlowSet(done: false, warmup: false, cardio: true, restSeconds: 0)])

/// Walks the flow by checking off whatever comes next, and records the labels in order.
private func walk(_ start: [FlowExercise]) -> [String] {
    var exercises = start
    var order: [String] = []
    while let path = WorkoutFlow.nextOpenSet(exercises) {
        let set = exercises[path.exercise].sets[path.set]
        order.append(WorkoutFlow.label(path, in: exercises) ?? (set.warmup ? "W\(path.exercise)" : "S\(path.exercise)"))
        var sets = exercises[path.exercise].sets
        sets[path.set] = FlowSet(done: true, warmup: set.warmup, cardio: set.cardio, restSeconds: set.restSeconds)
        exercises[path.exercise] = FlowExercise(superset: exercises[path.exercise].superset, strength: exercises[path.exercise].strength, sets: sets)
    }
    return order
}

@Suite("Workout flow with supersets")
struct WorkoutFlowTests {
    @Test func warmsUpBothMembersThenAlternatesRounds() {
        let pair = [lift(1, [warm(), work(), work()]), lift(1, [warm(), work(), work()])]
        #expect(walk(pair) == ["W0", "W1", "A1", "B1", "A2", "B2"])
    }

    @Test func aRoundHoldsOnlyMembersWithThatWorkSet() {
        let uneven = [lift(1, [work(), work(), work(), work()]), lift(1, [work(), work(), work()])]
        #expect(walk(uneven) == ["A1", "B1", "A2", "B2", "A3", "B3", "A4"])
    }

    @Test func restsOnlyWhenTheRoundIsClosedWithTheClosingSetsRest() {
        let started = [lift(1, [work(true, rest: 120)]), lift(1, [work(rest: 150)])]
        #expect(WorkoutFlow.after(SetPath(exercise: 0, set: 0), in: started, durationS: nil) == .next)

        let closed = [lift(1, [work(true, rest: 120)]), lift(1, [work(true, rest: 150)])]
        #expect(WorkoutFlow.after(SetPath(exercise: 1, set: 0), in: closed, durationS: nil) == .rest(seconds: 150))
    }

    @Test func checkingOffInAnotherOrderRestsAfterTheLastOne() {
        let bFirst = [lift(1, [work(rest: 120)]), lift(1, [work(true, rest: 150)])]
        #expect(WorkoutFlow.after(SetPath(exercise: 1, set: 0), in: bFirst, durationS: nil) == .next)

        let thenA = [lift(1, [work(true, rest: 120)]), lift(1, [work(true, rest: 150)])]
        #expect(WorkoutFlow.after(SetPath(exercise: 0, set: 0), in: thenA, durationS: nil) == .rest(seconds: 120))
    }

    @Test func aLongerMemberClosesItsLastRoundAlone() {
        let tail = [lift(1, [work(true), work(true)]), lift(1, [work(true)])]
        #expect(WorkoutFlow.after(SetPath(exercise: 0, set: 1), in: tail, durationS: nil) == .rest(seconds: 90))
    }

    @Test func warmupsAndPlainExercisesRestAsBefore() {
        let pair = [lift(1, [warm(true), work()]), lift(1, [work()])]
        #expect(WorkoutFlow.after(SetPath(exercise: 0, set: 0), in: pair, durationS: nil) == .rest(seconds: 60))

        let plain = [lift(nil, [work(true)]), lift(nil, [work()])]
        #expect(WorkoutFlow.after(SetPath(exercise: 0, set: 0), in: plain, durationS: nil) == .rest(seconds: 90))
    }

    @Test func aLoneNumberAndCardioNeverGroup() {
        #expect(WorkoutFlow.blocks([lift(1, [work()]), lift(nil, [work()]), lift(1, [work()])]) == [[0], [1], [2]])
        #expect(WorkoutFlow.blocks([lift(1, [work()]), rower]) == [[0], [1]])
        #expect(WorkoutFlow.label(SetPath(exercise: 0, set: 0), in: [lift(1, [work()])]) == nil)
    }

    @Test func labelsMembersByLetterAndRound() {
        let trio = [lift(2, [warm(), work(), work()]), lift(2, [work()]), lift(2, [work()])]
        #expect(WorkoutFlow.label(SetPath(exercise: 0, set: 2), in: trio) == "A2")
        #expect(WorkoutFlow.label(SetPath(exercise: 2, set: 0), in: trio) == "C1")
        #expect(WorkoutFlow.label(SetPath(exercise: 0, set: 0), in: trio) == nil)
    }
}

@Suite("Superset links")
struct SupersetLinksTests {
    @Test func joinsTwoPlainExercisesWithAFreshNumber() {
        #expect(SupersetLinks.linked([nil, nil, 1, 1], strength: [true, true, true, true], at: 0) == [2, 2, 1, 1])
    }

    @Test func growsAGroupAndMergesTwoGroups() {
        #expect(SupersetLinks.linked([1, 1, nil], strength: [true, true, true], at: 1) == [1, 1, 1])
        #expect(SupersetLinks.linked([1, 1, 2, 2], strength: [true, true, true, true], at: 1) == [1, 1, 1, 1])
    }

    @Test func refusesCardioAndAFifthMember() {
        #expect(SupersetLinks.linked([nil, nil], strength: [true, false], at: 0) == nil)
        #expect(SupersetLinks.linked([1, 1, 1, 1, nil], strength: [true, true, true, true, true], at: 3) == nil)
        #expect(SupersetLinks.linked([nil], strength: [true], at: 0) == nil)
    }

    @Test func keepsAnEqualNumberFurtherOnApart() {
        let linked = SupersetLinks.linked([nil, nil, nil, 1], strength: [true, true, true, true], at: 1)
        #expect(linked == [nil, 2, 2, 1])
    }

    @Test func dissolvesTheWholeGroup() {
        #expect(SupersetLinks.unlinked([1, 1, 1, nil, 1], at: 1) == [nil, nil, nil, nil, 1])
    }
}
