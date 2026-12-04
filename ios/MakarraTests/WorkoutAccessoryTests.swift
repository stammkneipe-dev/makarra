import Foundation
import Testing
@testable import Makarra

private let now = Date(timeIntervalSince1970: 1_796_000_000)

private func set(done: Bool, cardio: CardioInterval? = nil) -> WorkoutDraft.DraftSet {
    WorkoutDraft.DraftSet(id: UUID(), reps: 8, weightKg: 60, restSeconds: 90, done: done, cardio: cardio)
}

private func draft(_ exercises: [(String, [WorkoutDraft.DraftSet])]) throws -> WorkoutDraft {
    var draft = WorkoutDraft.free(performedOn: try #require(CalendarDate("2026-12-02")), clientRequestID: "app-1")
    draft.exercises = exercises.map { name, sets in
        WorkoutDraft.DraftExercise(id: UUID(), exerciseID: name.lowercased(), name: name, notes: nil, sets: sets)
    }
    return draft
}

@Suite("Workout accessory above the tab bar")
struct WorkoutAccessoryTests {
    @Test func namesTheExerciseWithTheNextOpenSetAndNoCountdownWithoutRest() throws {
        let content = WorkoutAccessoryContent(draft: try draft([("Bankdrücken", [set(done: true)]), ("Kniebeuge", [set(done: false)])]), now: now)
        #expect(content.title == "Kniebeuge")
        #expect(content.countdown == nil)
    }

    @Test func fallsBackToTrainingLäuftWithoutOpenSets() throws {
        #expect(WorkoutAccessoryContent(draft: try draft([]), now: now).title == "Training läuft")
        #expect(WorkoutAccessoryContent(draft: try draft([("Bankdrücken", [set(done: true)])]), now: now).title == "Training läuft")
    }

    @Test func countsDownARunningRest() throws {
        var running = try draft([("Bankdrücken", [set(done: true), set(done: false)])])
        running.rest.start(seconds: 90, now: now)
        let content = WorkoutAccessoryContent(draft: running, now: now.addingTimeInterval(30))
        #expect(content.countdown == .rest(now...now.addingTimeInterval(90)))
        #expect(content.countdown?.label == "Pause")
        #expect(content.title == "Bankdrücken")
    }

    @Test func countsARunningStopwatchUp() throws {
        var running = try draft([("Rudern", [set(done: false, cardio: .starter)])])
        let exercise = try #require(running.exercises.first)
        let started = running.startStopwatch(exerciseID: exercise.id, setID: exercise.sets[0].id, now: now)
        #expect(started)
        let content = WorkoutAccessoryContent(draft: running, now: now.addingTimeInterval(20))
        #expect(content.countdown == .stopwatch(now...now.addingTimeInterval(36_000)))
        #expect(content.countdown?.countsDown == false)
        #expect(content.countdown?.label == "Stoppuhr")
    }

    @Test func dropsACountdownThatHasRunOut() throws {
        var running = try draft([("Bankdrücken", [set(done: true)])])
        running.rest.start(seconds: 90, now: now)
        #expect(WorkoutAccessoryContent(draft: running, now: now.addingTimeInterval(90)).countdown == nil)
    }

    @Test func showsOnEveryTabButTheTrainingOneWhileAWorkoutRuns() {
        #expect(AppTab.training == .kraft)
        #expect(AppTab.tracking.showsWorkoutAccessory(workoutRunning: true))
        for tab in AppTab.allCases {
            #expect(tab.showsWorkoutAccessory(workoutRunning: true) == (tab != .kraft))
            #expect(!tab.showsWorkoutAccessory(workoutRunning: false))
        }
    }
}
