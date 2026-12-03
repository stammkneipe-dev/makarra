import Foundation
import Testing
@testable import Makarra

@Suite("Rest per exercise")
struct RestPerExerciseTests {
    private func set(_ rest: Int, warmup: Bool = false, done: Bool = false) -> WorkoutDraft.DraftSet {
        .init(id: UUID(), reps: 5, weightKg: 100, restSeconds: rest, done: done, warmup: warmup ? true : nil)
    }

    @Test func thePlanStepperChangesEveryWorkSetAndLeavesWarmupsAlone() throws {
        var item = PlanItem(
            exerciseID: "squat", name: "Kniebeuge",
            targets: .strength([.init(reps: 5, weightKg: 100, restSeconds: 120), .init(reps: 5, weightKg: 100, restSeconds: 90)]),
            warmups: [.init(reps: 10, weightKg: 20, restSeconds: 60)]
        )
        item.restSeconds = 195
        guard case .strength(let lifts) = item.targets else {
            Issue.record("expected strength")
            return
        }
        #expect(lifts.map(\.restSeconds) == [195, 195])
        #expect(item.warmups.map(\.restSeconds) == [60])
        item.restSeconds = 2_000
        #expect(item.restSeconds == 900)
    }

    @Test func aCardioItemHasNoRestToChange() {
        var item = PlanItem(exerciseID: "row", name: "Rudern", targets: .cardio([]))
        item.restSeconds = 60
        #expect(item.restSeconds == 0)
    }

    @Test func liveRestChangesOnlyOpenWorkSets() throws {
        var draft = WorkoutDraft.free(performedOn: try #require(CalendarDate("2026-12-03")), clientRequestID: "x")
        let id = UUID()
        draft.exercises = [.init(id: id, exerciseID: "squat", name: "Kniebeuge", notes: nil, sets: [
            set(60, warmup: true), set(120, done: true), set(120), set(120),
        ])]
        #expect(draft.restSeconds(of: draft.exercises[0]) == 120)
        draft.setRest(180, exerciseID: id)
        #expect(draft.exercises[0].sets.map(\.restSeconds) == [60, 120, 180, 180])
        #expect(draft.restSeconds(of: draft.exercises[0]) == 180)
    }
}
