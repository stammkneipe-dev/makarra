import Foundation
import Testing
@testable import Makarra

private let start = Date(timeIntervalSince1970: 1_796_000_000)

private func lift(_ superset: Int?, strength: Bool = true) -> FlowExercise {
    FlowExercise(superset: superset, strength: strength, sets: [])
}

private func set(done: Bool = false, rest: Int = 90) -> WorkoutDraft.DraftSet {
    WorkoutDraft.DraftSet(id: UUID(), reps: 8, weightKg: 60, restSeconds: rest, done: done)
}

private func exercise(_ name: String, superset: Int? = nil, sets: [WorkoutDraft.DraftSet]) -> WorkoutDraft.DraftExercise {
    WorkoutDraft.DraftExercise(id: UUID(), exerciseID: name.lowercased(), name: name, notes: nil, sets: sets, superset: superset)
}

/// Kniebeuge done, Bankdrücken and Rudern as superset 1, Rudergerät open: the 03.12. case of
/// issue #92 has the rower added last and moved to the top.
private func draft() throws -> WorkoutDraft {
    WorkoutDraft(
        clientRequestID: "app-order", planID: nil, title: "Freies Training", performedOn: try #require(CalendarDate("2026-12-03")),
        exercises: [
            exercise("Kniebeuge", sets: [set(done: true), set()]),
            exercise("Bankdrücken", superset: 1, sets: [set(rest: 120)]),
            exercise("Rudern", superset: 1, sets: [set(rest: 150)]),
            exercise("Rudergerät", sets: [WorkoutDraft.DraftSet.cardioStarter()]),
        ]
    )
}

private func names(_ draft: WorkoutDraft) -> [String] { draft.exercises.map(\.name) }

@Suite("Exercise order rules")
struct ExerciseOrderRuleTests {
    /// Plain, group of two, plain.
    private let flow = [lift(nil), lift(1), lift(1), lift(nil)]

    @Test func movesAPlainExerciseOneStepOrToTheTop() throws {
        let down = try #require(ExerciseOrder.moved(flow, at: 0, .down))
        #expect(down.order == [1, 2, 0, 3])
        let top = try #require(ExerciseOrder.moved(flow, at: 3, .top))
        #expect(top.order == [3, 0, 1, 2])
        #expect(top.supersets == [nil, nil, 1, 1])
    }

    @Test func movesASupersetAsABlockFromEitherMember() throws {
        let fromA = try #require(ExerciseOrder.moved(flow, at: 1, .up))
        let fromB = try #require(ExerciseOrder.moved(flow, at: 2, .up))
        #expect(fromA == fromB)
        #expect(fromA.order == [1, 2, 0, 3])
        #expect(fromA.supersets == [1, 1, nil, nil])
        #expect(try #require(ExerciseOrder.moved(flow, at: 2, .down)).order == [0, 3, 1, 2])
    }

    @Test func offersNoMoveThatChangesNothing() {
        #expect(!ExerciseOrder.canMove(flow, at: 0, .up))
        #expect(!ExerciseOrder.canMove(flow, at: 0, .top))
        #expect(!ExerciseOrder.canMove(flow, at: 3, .down))
        #expect(ExerciseOrder.canMove(flow, at: 1, .top))
        #expect(!ExerciseOrder.canMove([lift(nil)], at: 0, .down))
    }

    @Test func aDropBetweenTwoMembersLandsAfterTheGroup() throws {
        // List.onMove offset 2 is between the two members.
        let inside = try #require(ExerciseOrder.dropped(flow, from: 0, to: 2))
        #expect(inside.order == [1, 2, 0, 3])
        #expect(inside.supersets == [1, 1, nil, nil])
        // The last exercise already stands after the group, so the same drop changes nothing.
        #expect(ExerciseOrder.dropped(flow, from: 3, to: 2) == nil)
        let before = try #require(ExerciseOrder.dropped(flow, from: 3, to: 1))
        #expect(before.order == [0, 3, 1, 2])
    }

    @Test func aDraggedMemberTakesItsWholeGroup() throws {
        let dragged = try #require(ExerciseOrder.dropped(flow, from: 2, to: 4))
        #expect(dragged.order == [0, 3, 1, 2])
        #expect(dragged.supersets == [nil, nil, 1, 1])
        #expect(ExerciseOrder.dropped(flow, from: 1, to: 3) == nil)
    }

    @Test func twoGroupsWithTheSameNumberStayTwoGroups() throws {
        // Equal numbers apart are two groups; moving the plain one away would join them.
        let apart = [lift(2), lift(2), lift(nil), lift(2), lift(2)]
        let moved = try #require(ExerciseOrder.moved(apart, at: 2, .top))
        #expect(moved.order == [2, 0, 1, 3, 4])
        #expect(moved.supersets[1] == moved.supersets[2])
        #expect(moved.supersets[3] == moved.supersets[4])
        #expect(moved.supersets[2] != moved.supersets[3])
        #expect(WorkoutFlow.blocks(moved.supersets.map { lift($0) }) == [[0], [1, 2], [3, 4]])
    }

    @Test func aStrayNumberNeverJoinsAGroup() throws {
        // A lone number reads as plain; moved next to its group it must not become a third member.
        let stray = [lift(1), lift(1), lift(nil), lift(1)]
        let moved = try #require(ExerciseOrder.moved(stray, at: 3, .up))
        #expect(moved.order == [0, 1, 3, 2])
        #expect(moved.supersets == [1, 1, nil, nil])
    }
}

@Suite("Reordering the live workout")
struct LiveReorderTests {
    @Test func theRowerMovesToTheTopAndIsNextAtOnce() throws {
        var draft = try draft()
        #expect(draft.nextOpenExercise?.name == "Kniebeuge")
        draft.move(exerciseID: draft.exercises[3].id, .top)
        #expect(names(draft) == ["Rudergerät", "Kniebeuge", "Bankdrücken", "Rudern"])
        #expect(draft.nextOpenExercise?.name == "Rudergerät")
        #expect(draft.activityState.exerciseName == "Rudergerät")
    }

    @Test func theSupersetMovesUpAsABlockAndKeepsItsLetters() throws {
        var draft = try draft()
        draft.move(exerciseID: draft.exercises[2].id, .up)
        #expect(names(draft) == ["Bankdrücken", "Rudern", "Kniebeuge", "Rudergerät"])
        #expect(draft.exercises.map(\.superset) == [1, 1, nil, nil])
        #expect(draft.nextSetName == "A1 Bankdrücken")
        #expect(draft.letter(of: draft.exercises[1]) == "B")
    }

    @Test func aDragIntoTheSupersetLandsAfterIt() throws {
        var draft = try draft()
        draft.moveExercises(from: IndexSet(integer: 0), to: 2)
        #expect(names(draft) == ["Bankdrücken", "Rudern", "Kniebeuge", "Rudergerät"])
        #expect(draft.exercises.map(\.superset) == [1, 1, nil, nil])
        // Dropped between Bankdrücken and Rudern: lands right after the group.
        draft.moveExercises(from: IndexSet(integer: 3), to: 1)
        #expect(names(draft) == ["Bankdrücken", "Rudern", "Rudergerät", "Kniebeuge"])
        #expect(draft.exercises.map(\.superset) == [1, 1, nil, nil])
    }

    @Test func aRunningRestGoesOn() throws {
        var draft = try draft()
        draft.rest.start(seconds: 90, now: start)
        let running = draft.rest
        draft.move(exerciseID: draft.exercises[3].id, .top)
        #expect(draft.rest == running)
        #expect(draft.rest.endsAt == start.addingTimeInterval(90))
    }

    @Test func aRunningStopwatchGoesOnAndWritesIntoItsSet() throws {
        var draft = try draft()
        let rower = draft.exercises[3]
        let started = draft.startStopwatch(exerciseID: rower.id, setID: rower.sets[0].id, now: start)
        #expect(started)
        let running = draft.stopwatch
        draft.move(exerciseID: rower.id, .top)
        #expect(draft.stopwatch == running)
        let stopped = draft.stopStopwatch(now: start.addingTimeInterval(300))
        #expect(stopped?.setID == rower.sets[0].id)
        #expect(draft.exercises[0].sets[0].cardio?.durationS == 300)
    }

    @Test func theWatchStepsFollowTheNewOrder() throws {
        var draft = try draft()
        draft.move(exerciseID: draft.exercises[0].id, .down)
        let headings = draft.watchSnapshot.steps?.map(\.set.heading)
        #expect(headings == ["A1 Bankdrücken", "B1 Rudern", "Kniebeuge", "Rudergerät"])
        #expect(draft.watchSnapshot.next?.heading == "A1 Bankdrücken")
    }

    @Test func savingSendsTheNewOrder() throws {
        var draft = try draft()
        draft.exercises[1].sets[0].done = true
        draft.exercises[2].sets[0].done = true
        draft.move(exerciseID: draft.exercises[0].id, .down)
        guard case .strength(clientRequestID: _, performedOn: _, notes: _, exercises: let exercises) = try #require(draft.newWorkout()) else {
            Issue.record("not a strength workout")
            return
        }
        #expect(exercises.map(\.exerciseID) == ["bankdrücken", "rudern", "kniebeuge"])
        #expect(exercises.map(\.superset) == [1, 1, nil])
    }
}

@Suite("Reordering the plan editor")
struct PlanReorderTests {
    private func plan() -> PlanDraft {
        let rows: [(String, String, Int?)] = [("squat", "Kniebeuge", nil), ("bench", "Bankdrücken", 1), ("row", "Rudern", 1)]
        let items = rows.map { id, name, number in
            PlanItem(exerciseID: id, name: name, targets: .strength([])).grouped(number)
        }
        return PlanDraft(origin: .fresh, title: "Oberkörper", items: items, requestID: "app-plan")
    }

    @Test func theGroupMovesToTheTopAndTheBodyFollows() throws {
        var draft = plan()
        #expect(draft.canMove(draft.items[2], .top))
        #expect(!draft.canMove(draft.items[0], .up))
        draft.move(draft.items[2], .top)
        #expect(draft.items.map(\.name) == ["Bankdrücken", "Rudern", "Kniebeuge"])
        let today = try #require(CalendarDate("2026-12-04"))
        guard case .plan(let body, _) = try #require(draft.request(today: today)) else {
            Issue.record("not a plan")
            return
        }
        #expect(body.exercises.map(\.exerciseID) == ["bench", "row", "squat"])
        #expect(body.exercises.map(\.superset) == [1, 1, nil])
    }

    @Test func aDragCannotSplitTheGroup() {
        var draft = plan()
        draft.moveItems(from: IndexSet(integer: 0), to: 2)
        #expect(draft.items.map(\.name) == ["Bankdrücken", "Rudern", "Kniebeuge"])
        #expect(draft.items.map(\.superset) == [1, 1, nil])
    }
}
