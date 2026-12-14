import Foundation
import Testing
@testable import Makarra

private func catalogExercise(
    _ id: String = "other",
    _ name: String = "Schrägbank",
    kind: ExerciseKind = .strength,
    measure: ExerciseMeasure = .reps
) -> Exercise {
    Exercise(
        id: id, userID: nil, name: name, muscleGroup: "chest", kind: kind, videoURL: nil, nameDE: nil,
        instructions: [], instructionsDE: [], imageCount: 0, createdAt: Date(timeIntervalSince1970: 0),
        muscles: .absent, equipmentRaw: nil, notes: nil, archivedAt: nil, measureRaw: measure.rawValue,
        localizedName: nil, localizedInstructions: nil
    )
}

private func liveSet(_ done: Bool, hold: Int? = nil) -> WorkoutDraft.DraftSet {
    WorkoutDraft.DraftSet(
        id: UUID(), reps: 5, weightKg: 100, restSeconds: 120, done: done, hold: hold
    )
}

private func draft(superset: Int? = nil, sets: [WorkoutDraft.DraftSet]) throws -> WorkoutDraft {
    WorkoutDraft(
        clientRequestID: "app-1",
        planID: "plan-1",
        title: "Oberkörper",
        performedOn: try #require(CalendarDate("2026-12-02")),
        exercises: [
            WorkoutDraft.DraftExercise(
                id: UUID(), exerciseID: "old", name: "Bankdrücken", notes: "Sitz 4",
                sets: sets, superset: superset
            ),
            WorkoutDraft.DraftExercise(
                id: UUID(), exerciseID: "next", name: "Rudern", notes: nil,
                sets: [liveSet(false)], superset: nil
            ),
        ]
    )
}

@Suite("Swapping an exercise")
struct ExerciseSwapTests {
    @Test func decodesTheRankFieldsAroundAnExercise() throws {
        let base = catalogExercise()
        var object = try #require(
            JSONSerialization.jsonObject(with: try MakarraJSON.encode(base)) as? [String: Any]
        )
        object["shared_secondary"] = 2
        object["last_used_on"] = "2026-12-01"

        let suggestion = try MakarraJSON.decode(
            ExerciseSuggestion.self, from: JSONSerialization.data(withJSONObject: object)
        )

        #expect(suggestion.id == base.id)
        #expect(suggestion.sharedSecondary == 2)
        #expect(suggestion.lastUsedOn?.description == "2026-12-01")
    }

    @Test func beforeAnySetItReplacesTheEntryInPlace() throws {
        var current = try draft(superset: 2, sets: [liveSet(false), liveSet(false)])
        let entry = current.exercises[0]
        let neighbor = current.exercises[1]

        let swapped = current.swapExercise(exerciseID: entry.id, to: catalogExercise())

        #expect(swapped)
        #expect(current.exercises.count == 2)
        #expect(current.exercises[0].id == entry.id)
        #expect(current.exercises[0].exerciseID == "other")
        #expect(current.exercises[0].name == "Schrägbank")
        #expect(current.exercises[0].superset == 2)
        #expect(current.exercises[0].sets == entry.sets)
        #expect(current.exercises[1] == neighbor)
        #expect(current.planID == "plan-1")
    }

    @Test func doneSetsStayAndOpenSetsMove() throws {
        let done = liveSet(true)
        let open = [liveSet(false), liveSet(false)]
        var current = try draft(superset: 1, sets: [done] + open)
        let entry = current.exercises[0]

        let swapped = current.swapExercise(exerciseID: entry.id, to: catalogExercise())

        #expect(swapped)
        #expect(current.exercises.count == 3)
        #expect(current.exercises[0].id == entry.id)
        #expect(current.exercises[0].exerciseID == "old")
        #expect(current.exercises[0].sets.map(\.done) == [true])
        #expect(current.exercises[0].superset == nil)
        #expect(current.exercises[1].exerciseID == "other")
        #expect(current.exercises[1].sets == open)
        #expect(current.exercises[1].superset == 1)
        #expect(current.exercises[1].replacesExerciseID == "old")
        #expect(current.planID == "plan-1")
        #expect(current.title == "Oberkörper")
    }

    @Test func aRunningStopwatchFollowsItsSet() throws {
        let watchSet = liveSet(false, hold: 30)
        var current = try draft(sets: [liveSet(true), watchSet])
        let entry = current.exercises[0]

        let started = current.startStopwatch(exerciseID: entry.id, setID: watchSet.id, now: Date())

        #expect(started)

        let swapped = current.swapExercise(exerciseID: entry.id, to: catalogExercise(measure: .time))

        #expect(swapped)
        #expect(current.stopwatch?.exerciseID == current.exercises[1].id)
        #expect(current.stopwatch?.setID == watchSet.id)
    }

    @Test func aSwapAcrossSetModesIsRefused() throws {
        var reps = try draft(sets: [liveSet(true), liveSet(false)])
        let entry = reps.exercises[0]
        let before = reps

        let toTime = reps.swapExercise(exerciseID: entry.id, to: catalogExercise(measure: .time))
        let toCardio = reps.swapExercise(exerciseID: entry.id, to: catalogExercise(kind: .cardio))
        let toBike = reps.swapExercise(exerciseID: entry.id, to: catalogExercise(kind: .bike))

        #expect(!toTime)
        #expect(!toCardio)
        #expect(!toBike)
        #expect(reps == before)

        var held = try draft(sets: [liveSet(true), liveSet(false, hold: 30)])
        let heldEntry = held.exercises[0]
        let toReps = held.swapExercise(exerciseID: heldEntry.id, to: catalogExercise())
        let heldToTime = held.swapExercise(exerciseID: heldEntry.id, to: catalogExercise(measure: .time))

        #expect(!toReps)
        #expect(heldToTime)
    }

    @Test func aSplitSupersetMemberLeavesTheGroupAtFour() throws {
        let date = try #require(CalendarDate("2026-12-02"))
        let member = WorkoutDraft.DraftExercise(
            id: UUID(), exerciseID: "old", name: "Bankdrücken", notes: nil,
            sets: [liveSet(true), liveSet(false)], superset: 1
        )
        let others = (0..<3).map { _ in
            WorkoutDraft.DraftExercise(
                id: UUID(), exerciseID: "x", name: "X", notes: nil,
                sets: [liveSet(false), liveSet(false)], superset: 1
            )
        }
        var current = WorkoutDraft(
            clientRequestID: "app-1", planID: "plan-1", title: "Oberkörper", performedOn: date,
            exercises: [member] + others
        )

        let swapped = current.swapExercise(exerciseID: member.id, to: catalogExercise())

        #expect(swapped)
        #expect(current.exercises.count == 5)
        #expect(current.exercises[0].superset == nil)
        #expect(current.exercises.filter { $0.superset == 1 }.count == 4)
    }

    @Test func swappingBackMergesIntoTheOriginalAndClearsTheMarker() throws {
        var current = try draft(superset: 1, sets: [liveSet(true), liveSet(false), liveSet(false)])
        let entry = current.exercises[0]
        let swapped = current.swapExercise(exerciseID: entry.id, to: catalogExercise())

        #expect(swapped)

        let movedID = current.exercises[1].id
        let back = current.swapExercise(exerciseID: movedID, to: catalogExercise("old", "Bankdrücken"))

        #expect(back)
        #expect(current.exercises.count == 2)
        #expect(current.exercises[0].exerciseID == "old")
        #expect(current.exercises[0].replacesExerciseID == nil)
        #expect(current.exercises[0].sets.count == 3)
        #expect(current.exercises[0].superset == 1)
    }

    @Test func nothingOpenOrTheSameExerciseChangesNothing() throws {
        var finished = try draft(sets: [liveSet(true)])

        let swappedFinished = finished.swapExercise(exerciseID: finished.exercises[0].id, to: catalogExercise())

        #expect(!swappedFinished)
        #expect(finished.exercises.count == 2)

        var open = try draft(sets: [liveSet(false)])

        let swappedSame = open.swapExercise(exerciseID: open.exercises[0].id, to: catalogExercise("old", "Bankdrücken"))

        #expect(!swappedSame)
        #expect(open.exercises[0].exerciseID == "old")
    }
}
