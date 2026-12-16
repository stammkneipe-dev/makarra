import Foundation
import Testing
@testable import Makarra

// Issue #227: the floating button checks off the next set and only finishes when all are done.

private let validToken = "ft_" + String(repeating: "f", count: 43)
private let start = Date(timeIntervalSince1970: 1_796_000_000)

private func set(done: Bool = false, warmup: Bool = false) -> WorkoutDraft.DraftSet {
    WorkoutDraft.DraftSet(id: UUID(), reps: 8, weightKg: 60, restSeconds: 90, done: done, warmup: warmup ? true : nil)
}

private func hold(done: Bool = false) -> WorkoutDraft.DraftSet {
    WorkoutDraft.DraftSet(id: UUID(), reps: 1, weightKg: nil, restSeconds: 60, done: done, hold: 45)
}

private func exercise(_ name: String, superset: Int? = nil, sets: [WorkoutDraft.DraftSet]) -> WorkoutDraft.DraftExercise {
    WorkoutDraft.DraftExercise(id: UUID(), exerciseID: name.lowercased(), name: name, notes: nil, sets: sets, superset: superset)
}

private func draft(_ exercises: [WorkoutDraft.DraftExercise]) throws -> WorkoutDraft {
    WorkoutDraft(
        clientRequestID: "app-floating", planID: nil, title: "Freies Training", performedOn: try #require(CalendarDate("2026-12-09")),
        exercises: exercises
    )
}

private func target(_ exercise: WorkoutDraft.DraftExercise, _ set: Int) -> SetTarget {
    SetTarget(exercise: exercise.id, set: exercise.sets[set].id)
}

private final class MemoryDraftStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    init(_ draft: WorkoutDraft?) { stored = draft }
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) { stored = draft }
}

private struct SilentNotifier: RestNotifier {
    func schedule(at date: Date, title: String, body: String) async {}
    func cancel() async {}
}

@MainActor
private struct NoActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {}
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

private struct OfflineTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) { throw URLError(.notConnectedToInternet) }
}

@MainActor
private func model(_ draft: WorkoutDraft) -> TrainingModel {
    let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: OfflineTransport(), tokens: tokens) }
    return TrainingModel(
        app: login, store: MemoryDraftStore(draft), notifier: SilentNotifier(), activity: NoActivity(), now: { start },
        defaultRest: { 90 }, session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), sleep: { _ in },
        watch: RecordingMirror(), watchStarter: FakeWatchStarter()
    )
}

struct FloatingActionTests {
    @Test func anOpenRepSetIsCheckedOffNextNamingExerciseAndSet() throws {
        let bench = exercise("Bankdrücken", sets: [set(done: true), set()])
        #expect(try draft([bench]).floatingAction == .completeNext(target(bench, 1), label: "Bankdrücken · Satz 2"))
    }

    @Test func warmUpsComeFirstLikeOnTheWatch() throws {
        let squat = exercise("Kniebeuge", sets: [set(warmup: true), set()])
        #expect(try draft([squat]).floatingAction == .completeNext(target(squat, 0), label: "Kniebeuge · Aufwärmen 1"))
    }

    @Test func aSupersetAlternatesMembersInFlowOrder() throws {
        let bench = exercise("Bankdrücken", superset: 1, sets: [set(done: true), set()])
        let row = exercise("Rudern", superset: 1, sets: [set(), set()])
        #expect(try draft([bench, row]).floatingAction == .completeNext(target(row, 0), label: "Rudern · B1"))
    }

    @Test func anOpenTimeOrCardioSetStartsItsStopwatch() throws {
        let plank = exercise("Plank", sets: [hold()])
        #expect(try draft([plank]).floatingAction == .startStopwatch(target(plank, 0), label: "Plank · Satz 1"))

        let rower = exercise("Rudergerät", sets: [WorkoutDraft.DraftSet.cardioStarter()])
        #expect(try draft([rower]).floatingAction == .startStopwatch(target(rower, 0), label: "Rudergerät · Intervall 1"))
    }

    @Test func aRunningStopwatchIsStopped() throws {
        let plank = exercise("Plank", sets: [hold()])
        var running = try draft([plank])
        let started = running.startStopwatch(exerciseID: plank.id, setID: plank.sets[0].id, now: start)
        #expect(started)
        #expect(running.floatingAction == .stopStopwatch)
    }

    @Test func finishesOnlyWhenEverySetIsDone() throws {
        let bench = exercise("Bankdrücken", sets: [set(done: true), set(done: true)])
        let done = try draft([bench])
        #expect(done.floatingAction == .finish)
        #expect(done.openSetCount == 0)
    }

    @Test func nothingToDoWithoutOpenSetsOrAWorkSet() throws {
        #expect(try draft([]).floatingAction == .none)
        let warmedUp = exercise("Kniebeuge", sets: [set(done: true, warmup: true)])
        #expect(try draft([warmedUp]).floatingAction == .none)
    }

    @Test func countsOpenSetsForTheConfirmation() throws {
        let bench = exercise("Bankdrücken", sets: [set(done: true), set(), set(warmup: true)])
        #expect(try draft([bench]).openSetCount == 2)
    }

    /// #310: the list marks exactly the set the bar acts on.
    @Test func highlightsTheNextSetAndOnlyThatOne() throws {
        let bench = exercise("Bankdrücken", sets: [set(done: true), set()])
        let next = try #require(try draft([bench]).setHighlight)
        #expect(next == SetHighlight(target: target(bench, 1), status: .next))
        #expect(next.status(exerciseID: bench.id, setID: bench.sets[1].id) == .next)
        #expect(next.status(exerciseID: bench.id, setID: bench.sets[0].id) == nil)
    }

    @Test func highlightsTheRunningStopwatch() throws {
        let plank = exercise("Plank", sets: [hold()])
        var running = try draft([plank])
        let started = running.startStopwatch(exerciseID: plank.id, setID: plank.sets[0].id, now: start)
        #expect(started)
        #expect(running.setHighlight == SetHighlight(target: target(plank, 0), status: .running))
    }

    @Test func marksNothingWhenFinishingOrWithNothingToDo() throws {
        let done = try draft([exercise("Bankdrücken", sets: [set(done: true)])])
        #expect(done.floatingAction == .finish)
        #expect(done.setHighlight == nil)
        #expect(try draft([]).setHighlight == nil)
    }
}

@MainActor
struct FloatingActionModelTests {
    @Test func completeNextChecksTheSetOffAndStartsItsRestLikeTheRowCheck() async throws {
        let bench = exercise("Bankdrücken", sets: [set(), set()])
        let training = model(try draft([bench]))
        let action = try #require(training.draft?.floatingAction)
        await training.perform(action)
        let after = try #require(training.draft)
        #expect(after.exercises[0].sets.map(\.done) == [true, false])
        #expect(after.rest.endsAt == start.addingTimeInterval(90))
        #expect(after.floatingAction == .completeNext(target(bench, 1), label: "Bankdrücken · Satz 2"))
    }

    @Test func aStaleTapDoesNotUncheckTheSetItJustCompleted() async throws {
        let bench = exercise("Bankdrücken", sets: [set(), set()])
        let training = model(try draft([bench]))
        let first = try #require(training.draft?.floatingAction)
        await training.perform(first)
        await training.perform(first)
        #expect(training.draft?.exercises[0].sets.map(\.done) == [true, false])
    }

    @Test func startThenStopRunsTheStopwatchAndChecksTheSetOff() async throws {
        let plank = exercise("Plank", sets: [hold()])
        let training = model(try draft([plank]))
        await training.perform(try #require(training.draft?.floatingAction))
        #expect(training.draft?.stopwatch?.setID == plank.sets[0].id)
        await training.perform(.stopStopwatch)
        #expect(training.draft?.stopwatch == nil)
        #expect(training.draft?.exercises[0].sets[0].done == true)
        #expect(training.draft?.floatingAction == .finish)
    }

    @Test func finishIsLeftToTheConfirmation() async throws {
        let bench = exercise("Bankdrücken", sets: [set(done: true)])
        let training = model(try draft([bench]))
        await training.perform(.finish)
        #expect(training.draft != nil)
        #expect(!training.finishing)
    }
}
