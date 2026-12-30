import Foundation
import Testing
@testable import Makarra

private func catalogExercise(
    _ id: String = "other",
    _ name: String = "Schrägbank",
    kind: ExerciseKind = .strength,
    measure: ExerciseMeasure = .reps,
    equipmentRaw: String? = nil
) -> Exercise {
    Exercise(
        id: id, userID: nil, name: name, muscleGroup: "chest", kind: kind, videoURL: nil, nameDE: nil,
        instructions: [], instructionsDE: [], imageCount: 0, createdAt: Date(timeIntervalSince1970: 0),
        muscles: .absent, equipmentRaw: equipmentRaw, notes: nil, archivedAt: nil, measureRaw: measure.rawValue,
        localizedName: nil, localizedInstructions: nil
    )
}

private func liveSet(_ done: Bool, hold: Int? = nil) -> WorkoutDraft.DraftSet {
    WorkoutDraft.DraftSet(
        id: UUID(), reps: 5, weightKg: 100, restSeconds: 120, done: done, hold: hold
    )
}

private func draft(superset: Int? = nil, sets: [WorkoutDraft.DraftSet], equipmentRaw: String? = nil) throws -> WorkoutDraft {
    WorkoutDraft(
        clientRequestID: "app-1",
        planID: "plan-1",
        title: "Oberkörper",
        performedOn: try #require(CalendarDate("2026-12-02")),
        exercises: [
            WorkoutDraft.DraftExercise(
                id: UUID(), exerciseID: "old", name: "Bankdrücken", notes: "Sitz 4",
                sets: sets, equipmentRaw: equipmentRaw, superset: superset
            ),
            WorkoutDraft.DraftExercise(
                id: UUID(), exerciseID: "next", name: "Rudern", notes: nil,
                sets: [liveSet(false)], superset: nil
            ),
        ]
    )
}

private func flow(_ draft: WorkoutDraft) -> [FlowExercise] {
    draft.exercises.map { entry in
        FlowExercise(
            superset: entry.superset,
            strength: !entry.isCardio,
            sets: entry.sets.map {
                FlowSet(done: $0.done, warmup: $0.isWarmup, cardio: $0.cardio != nil, restSeconds: $0.restSeconds)
            },
            roundOffset: entry.roundOffset ?? 0
        )
    }
}

private struct FlowStep: Equatable {
    let rest: Int
    let after: AfterSet
}

/// The open sets in the flow's order, each with what checking it off starts.
private func steps(_ start: WorkoutDraft) -> [FlowStep] {
    var exercises = flow(start)
    var seen: [FlowStep] = []
    while let path = WorkoutFlow.nextOpenSet(exercises) {
        let set = exercises[path.exercise].sets[path.set]
        let sets = exercises[path.exercise].sets.enumerated().map { index, candidate in
            index == path.set
                ? FlowSet(done: true, warmup: candidate.warmup, cardio: candidate.cardio, restSeconds: candidate.restSeconds)
                : candidate
        }
        exercises[path.exercise] = FlowExercise(
            superset: exercises[path.exercise].superset,
            strength: exercises[path.exercise].strength,
            sets: sets,
            roundOffset: exercises[path.exercise].roundOffset
        )
        seen.append(FlowStep(rest: set.restSeconds, after: WorkoutFlow.after(path, in: exercises)))
    }
    return seen
}

/// A superset of `size` members, three work sets each, the first round done.
private func supersetDraft(_ size: Int) throws -> WorkoutDraft {
    WorkoutDraft(
        clientRequestID: "app-1",
        planID: "plan-1",
        title: "Oberkörper",
        performedOn: try #require(CalendarDate("2026-12-02")),
        exercises: (0..<size).map { member in
            WorkoutDraft.DraftExercise(
                id: UUID(), exerciseID: "ex-\(member)", name: "Übung \(member)", notes: nil,
                sets: (0..<3).map { index in
                    WorkoutDraft.DraftSet(
                        id: UUID(), reps: 8, weightKg: 50, restSeconds: 100 + member * 10 + index,
                        done: index == 0
                    )
                },
                superset: 1
            )
        }
    )
}

@Suite("Swapping an exercise")
struct ExerciseSwapTests {
    @Test func swappingAMemberKeepsOneGroupWithTheSameSteps() throws {
        for size in 3...4 {
            for member in [0, 1, size - 1] {
                var current = try supersetDraft(size)
                let before = steps(current)

                let swapped = current.swapExercise(exerciseID: current.exercises[member].id, to: catalogExercise())

                #expect(swapped)
                let groups = WorkoutFlow.blocks(flow(current)).filter { $0.count > 1 }

                #expect(groups.count == 1)
                #expect(groups.first?.count == size)
                #expect(current.exercises.filter { $0.superset == 1 }.count == size)
                #expect(steps(current) == before)
            }
        }
    }

    /// Issue #298: swapping a member back restores its slot, so rounds and rest are the original ones.
    @Test func swappingBackRestoresThePositionInTheGroup() throws {
        for size in 3...4 {
            for member in [0, 1, size - 1] {
                var current = try supersetDraft(size)
                let before = steps(current)
                let ids = current.exercises.map(\.id)
                let entry = current.exercises[member]

                let swapped = current.swapExercise(exerciseID: entry.id, to: catalogExercise())
                #expect(swapped)
                let moved = try #require(current.exercises.first { $0.replacesExerciseID == entry.exerciseID })
                let back = current.swapExercise(exerciseID: moved.id, to: catalogExercise(entry.exerciseID, entry.name))
                #expect(back)

                #expect(current.exercises.map(\.id) == ids)
                #expect(current.exercises.filter { $0.superset == 1 }.count == size)
                #expect(steps(current) == before)
            }
        }
    }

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
        let cleared = entry.sets.map { set in var copy = set; copy.weightKg = nil; return copy }
        #expect(current.exercises[0].sets == cleared)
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
        let clearedOpen = open.map { set in var copy = set; copy.weightKg = nil; return copy }
        #expect(current.exercises[1].sets == clearedOpen)
        #expect(current.exercises[0].sets[0].weightKg == done.weightKg)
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

    /// ADR-029: the plate hint follows the swapped-to exercise, in place, split, and back.
    @Test func equipmentFollowsEverySwapPath() throws {
        let dumbbell = catalogExercise(equipmentRaw: "dumbbell")
        let barbell = catalogExercise("old", "Bankdrücken", equipmentRaw: "barbell")

        var inPlace = try draft(sets: [liveSet(false), liveSet(false)], equipmentRaw: "barbell")
        let toDumbbell = inPlace.swapExercise(exerciseID: inPlace.exercises[0].id, to: dumbbell)
        #expect(toDumbbell)
        #expect(inPlace.exercises[0].equipment == .dumbbell)
        let backToBarbell = inPlace.swapExercise(exerciseID: inPlace.exercises[0].id, to: barbell)
        #expect(backToBarbell)
        #expect(inPlace.exercises[0].equipment == .barbell)

        var split = try draft(sets: [liveSet(true), liveSet(false)], equipmentRaw: "barbell")
        let splitSwap = split.swapExercise(exerciseID: split.exercises[0].id, to: dumbbell)
        #expect(splitSwap)
        #expect(split.exercises[0].equipment == .barbell)
        #expect(split.exercises[1].equipment == .dumbbell)

        let mergedBack = split.swapExercise(exerciseID: split.exercises[1].id, to: barbell)
        #expect(mergedBack)
        #expect(split.exercises.count == 2)
        #expect(split.exercises[0].equipment == .barbell)
    }

    @Test func openWeightsClearOnSwapIncludingWarmupsAndZero() throws {
        var warmup = liveSet(false)
        warmup.warmup = true
        var zero = liveSet(false)
        zero.weightKg = 0
        var inPlace = try draft(sets: [warmup, liveSet(false), zero])
        let entry = inPlace.exercises[0]
        let inPlaceSwap = inPlace.swapExercise(exerciseID: entry.id, to: catalogExercise())
        #expect(inPlaceSwap)
        #expect(inPlace.exercises[0].sets.map(\.weightKg) == [nil, nil, nil])

        var split = try draft(sets: [liveSet(true), warmup, zero])
        let splitEntry = split.exercises[0]
        let splitSwap = split.swapExercise(exerciseID: splitEntry.id, to: catalogExercise())
        #expect(splitSwap)
        #expect(split.exercises[0].sets.map(\.weightKg) == [100])
        #expect(split.exercises[1].sets.map(\.weightKg) == [nil, nil])
    }

    @Test func swappingBackClearsTheNewExercisesWeightFromOpenSets() throws {
        var current = try draft(sets: [liveSet(true), liveSet(false)])
        let entry = current.exercises[0]
        let swapped = current.swapExercise(exerciseID: entry.id, to: catalogExercise())
        #expect(swapped)
        let movedID = current.exercises[1].id
        for index in current.exercises[1].sets.indices {
            current.exercises[1].sets[index].weightKg = 30
        }
        let back = current.swapExercise(exerciseID: movedID, to: catalogExercise("old", "Bankdrücken"))
        #expect(back)
        #expect(current.exercises[0].sets.map(\.weightKg) == [100, nil])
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
