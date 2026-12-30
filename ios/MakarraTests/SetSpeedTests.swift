import Foundation
import Testing
@testable import Makarra

// Issue #125: prefilled weights, 1 kg weight steps, "Wie Satz davor", and a work set added mid-session.

private let start = Date(timeIntervalSince1970: 1_796_000_000)

private let rowJSON = #"{"id":"row","user_id":null,"name":"Row","muscle_group":"back","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-12-01T00:00:00.000Z"}"#
private let otherJSON = #"{"id":"other","user_id":null,"name":"Other","muscle_group":"chest","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-12-01T00:00:00.000Z"}"#

private func work(_ reps: Int = 8, _ kg: Double? = nil, done: Bool = false) -> WorkoutDraft.DraftSet {
    WorkoutDraft.DraftSet(id: UUID(), reps: reps, weightKg: kg, restSeconds: 90, done: done)
}

private func draft(_ sets: [WorkoutDraft.DraftSet]) throws -> WorkoutDraft {
    var free = WorkoutDraft.free(performedOn: try #require(CalendarDate("2026-12-08")), clientRequestID: "app-1")
    free.exercises = [.init(id: UUID(), exerciseID: "row", name: "Row", notes: nil, sets: sets)]
    return free
}

struct WeightStepTests {
    @Test(arguments: [
        (nil, 1, 1), (60.0, 1, 61), (60.0, -1, 59), (0.5, -1, 0.0),
        (499.5, 1, 500.0), (61.25, 1, 62.25), (61.25, -1, 60.25), (61.25, 0.5, 61.75), (0.1, 0.2, 0.3),
    ] as [(Double?, Double, Double)])
    func stepsWithinTheAPIRange(weight: Double?, delta: Double, expected: Double) {
        #expect(WeightInput.stepped(weight, by: delta) == expected)
    }

    @Test func oneKiloOnTheButtonsHalfAKiloInTheMenu() {
        #expect(WeightInput.step == 1)
        #expect(WeightInput.smallStep == 0.5)
    }
}

struct DraftSetSpeedTests {
    @Test func prefillFillsOnlyOpenEmptyWorkSets() throws {
        var warmup = work(10, nil)
        warmup.warmup = true
        var subject = try draft([warmup, work(8, nil), work(8, 70), work(8, nil, done: true)])
        let id = subject.exercises[0].id
        subject.prefill(exerciseID: id, weightKg: 62.5)
        #expect(subject.exercises[0].sets.map(\.weightKg) == [nil, 62.5, 70, nil])
    }

    @Test func bodyweightHistoryPrefillsNothing() throws {
        var subject = try draft([work(), work()])
        subject.prefill(exerciseID: subject.exercises[0].id, weightKg: 0)
        #expect(subject.exercises[0].sets.allSatisfy { $0.weightKg == nil })
    }

    @Test func onlyExercisesWithoutAnyWorkWeightAskForAHint() throws {
        var subject = try draft([work(), work()])
        #expect(subject.exercisesNeedingWeight.count == 1)
        subject.exercises[0].sets[1].weightKg = 50
        #expect(subject.exercisesNeedingWeight.isEmpty)
    }

    @Test func addWorkSetCopiesTheLastWorkSet() throws {
        var subject = try draft([work(8, 60, done: true), work(6, 62.5)])
        subject.addWorkSet(exerciseID: subject.exercises[0].id)
        let added = subject.exercises[0].sets.last
        #expect(subject.exercises[0].sets.count == 3)
        #expect(added?.reps == 6)
        #expect(added?.weightKg == 62.5)
        #expect(added?.done == false)
        #expect(added?.isWarmup == false)
    }

    @Test func copyPreviousTakesRepsAndWeight() throws {
        var subject = try draft([work(5, 80, done: true), work(8, nil)])
        let exercise = subject.exercises[0]
        #expect(subject.previousWorkSet(exerciseID: exercise.id, setID: exercise.sets[0].id) == nil)
        subject.copyPrevious(exerciseID: exercise.id, setID: exercise.sets[1].id)
        #expect(subject.exercises[0].sets[1].reps == 5)
        #expect(subject.exercises[0].sets[1].weightKg == 80)
    }

    @Test func copyPreviousIsOfferedOnlyWhereItChangesAnOpenSet() throws {
        let subject = try draft([work(5, 80, done: true), work(5, 80), work(8, nil), work(8, nil, done: true)])
        let exercise = subject.exercises[0]
        let offered = exercise.sets.map { subject.canCopyPrevious(exerciseID: exercise.id, setID: $0.id) }
        #expect(offered == [false, false, true, false])
    }

    @Test func theAdjusterClosesOnceItsSetIsDone() throws {
        var subject = try draft([work(8, 60), work(8, 60)])
        let exercise = subject.exercises[0]
        let first = SetValueSelection(exerciseID: exercise.id, setID: exercise.sets[0].id, field: .weight)
        #expect(subject.isOpen(first))
        subject.exercises[0].sets[0].done = true
        #expect(!subject.isOpen(first))
        #expect(!subject.isOpen(SetValueSelection(exerciseID: exercise.id, setID: UUID(), field: .reps)))
    }

    @Test func correctingADoneSetDoesNotCloseTheAdjuster() throws {
        let previous = try draft([work(8, 60, done: true)])
        var subject = previous
        let exercise = subject.exercises[0]
        let selection = SetValueSelection(exerciseID: exercise.id, setID: exercise.sets[0].id, field: .weight)
        subject.exercises[0].sets[0].weightKg = 61
        #expect(!subject.shouldCloseAdjuster(selection, after: previous))
    }

    @Test func completingOrRemovingTheSelectedSetClosesTheAdjuster() throws {
        let previous = try draft([work(8, 60)])
        var subject = previous
        let exercise = subject.exercises[0]
        let selection = SetValueSelection(exerciseID: exercise.id, setID: exercise.sets[0].id, field: .reps)
        #expect(!subject.shouldCloseAdjuster(selection, after: previous))
        subject.exercises[0].sets[0].done = true
        #expect(subject.shouldCloseAdjuster(selection, after: previous))
        subject.exercises[0].sets.removeAll()
        #expect(subject.shouldCloseAdjuster(selection, after: previous))
    }

    @Test func checkingASetSeedsTheNextEmptyOne() throws {
        var subject = try draft([work(8, 60, done: true), work(8, nil), work(8, nil)])
        subject.seedNextWeight(after: SetPath(exercise: 0, set: 0))
        #expect(subject.exercises[0].sets.map(\.weightKg) == [60, 60, nil])
    }

    @Test func aTypedNextWeightIsKept() throws {
        var subject = try draft([work(8, 60, done: true), work(8, 55)])
        subject.seedNextWeight(after: SetPath(exercise: 0, set: 0))
        #expect(subject.exercises[0].sets[1].weightKg == 55)
    }
}

private final class MemoryStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) { stored = draft }
}

private struct Quiet: RestNotifier {
    func schedule(at date: Date, title: String, body: String) async {}
    func cancel() async {}
}

private struct NoLiveActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {}
}

private final class Vault: TokenVault, @unchecked Sendable {
    func token() throws(TokenStoreError) -> String? { "ft_" + String(repeating: "p", count: 43) }
    func save(_ token: String) throws(TokenStoreError) {}
    func delete() throws(TokenStoreError) {}
}

/// Answers the progression of `row` and fails everything else, like a gym without signal.
private struct ProgressionTransport: HTTPTransport {
    let body: String?

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        guard let body, let url = request.url, url.path == "/api/exercises/row/progression",
              let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)
        else { throw URLError(.notConnectedToInternet) }
        return (Data(body.utf8), response)
    }
}

@MainActor
private func model(_ progression: String?) -> TrainingModel {
    let transport = ProgressionTransport(body: progression)
    let login = LoginState(vault: Vault()) { tokens in APIClient(transport: transport, tokens: tokens) }
    return TrainingModel(
        app: login, store: MemoryStore(), notifier: Quiet(), activity: NoLiveActivity(), now: { start }, defaultRest: { 90 },
        session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), sleep: { try await Task.sleep(for: $0) }
    )
}

/// Answers the progression of each catalog id from the map, like a gym with history for some exercises.
private struct MappedProgressionTransport: HTTPTransport {
    let bodies: [String: String]

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        guard let url = request.url, url.path.hasPrefix("/api/exercises/"), url.path.hasSuffix("/progression"),
              let id = url.pathComponents.dropFirst(3).first, let body = bodies[id],
              let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)
        else { throw URLError(.notConnectedToInternet) }
        return (Data(body.utf8), response)
    }
}

@MainActor
private func swapModel(_ progressions: [String: String]) -> TrainingModel {
    let transport = MappedProgressionTransport(bodies: progressions)
    let login = LoginState(vault: Vault()) { tokens in APIClient(transport: transport, tokens: tokens) }
    return TrainingModel(
        app: login, store: MemoryStore(), notifier: Quiet(), activity: NoLiveActivity(), now: { start }, defaultRest: { 90 },
        session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), sleep: { try await Task.sleep(for: $0) }
    )
}

private let addWeight75 = #"{"exercise_id":"row","suggestion":{"kind":"add_weight","weight_kg":75,"reps":8,"sets":3}}"#
private let addWeight30 = #"{"exercise_id":"other","suggestion":{"kind":"add_weight","weight_kg":30,"reps":8,"sets":3}}"#
private let noHistory = #"{"exercise_id":"other","suggestion":{"kind":"no_history","sets":3,"reps":8}}"#

@MainActor
struct PrefillModelTests {
    @Test func addedExerciseTakesTheSuggestedWeight() async throws {
        let subject = model(#"{"exercise_id":"row","suggestion":{"kind":"add_weight","weight_kg":62.5,"reps":8,"sets":3}}"#)
        subject.startFree()
        subject.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(rowJSON.utf8)))
        await subject.settlePrefill()
        #expect(subject.draft?.exercises.first?.sets.map(\.weightKg) == [62.5, 62.5, 62.5])
    }

    @Test func swappedExerciseTakesItsOwnHintInsteadOfTheCarriedWeight() async throws {
        let subject = swapModel(["row": addWeight75, "other": addWeight30])
        subject.startFree()
        subject.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(rowJSON.utf8)))
        await subject.settlePrefill()
        let row = try #require(subject.draft?.exercises.first)
        #expect(row.sets.map(\.weightKg) == [75, 75, 75])
        subject.swapExercise(exerciseID: row.id, to: try MakarraJSON.decode(Exercise.self, from: Data(otherJSON.utf8)))
        await subject.settlePrefill()
        #expect(subject.draft?.exercises.first?.exerciseID == "other")
        #expect(subject.draft?.exercises.first?.sets.map(\.weightKg) == [30, 30, 30])
    }

    @Test func swappedExerciseWithoutAHintClearsTheCarriedWeight() async throws {
        let subject = swapModel(["row": addWeight75, "other": noHistory])
        subject.startFree()
        subject.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(rowJSON.utf8)))
        await subject.settlePrefill()
        let row = try #require(subject.draft?.exercises.first)
        #expect(row.sets.map(\.weightKg) == [75, 75, 75])
        subject.swapExercise(exerciseID: row.id, to: try MakarraJSON.decode(Exercise.self, from: Data(otherJSON.utf8)))
        await subject.settlePrefill()
        #expect(subject.draft?.exercises.first?.exerciseID == "other")
        #expect(subject.draft?.exercises.first?.sets.allSatisfy { $0.weightKg == nil } == true)
    }

    @Test func splitSwapFillsOpenSetsAndKeepsDoneWeights() async throws {
        let subject = swapModel(["row": addWeight75, "other": addWeight30])
        subject.startFree()
        subject.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(rowJSON.utf8)))
        await subject.settlePrefill()
        let row = try #require(subject.draft?.exercises.first)
        await subject.toggleSet(exerciseID: row.id, setID: row.sets[0].id, at: start)
        subject.swapExercise(exerciseID: row.id, to: try MakarraJSON.decode(Exercise.self, from: Data(otherJSON.utf8)))
        await subject.settlePrefill()
        #expect(subject.draft?.exercises.map { $0.sets.map(\.weightKg) } == [[75], [30, 30]])
    }

    @Test func offlineLeavesTheWeightsEmpty() async throws {
        let subject = model(nil)
        subject.startFree()
        subject.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(rowJSON.utf8)))
        await subject.settlePrefill()
        #expect(subject.draft?.exercises.first?.sets.allSatisfy { $0.weightKg == nil } == true)
    }

    @Test func checkingOffSeedsTheNextSetAndStepsMoveByOneKilo() async throws {
        let subject = model(nil)
        subject.startFree()
        subject.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(rowJSON.utf8)))
        await subject.settlePrefill()
        let exercise = try #require(subject.draft?.exercises.first)
        subject.stepWeight(by: WeightInput.step, exerciseID: exercise.id, setID: exercise.sets[0].id)
        subject.stepWeight(by: WeightInput.step, exerciseID: exercise.id, setID: exercise.sets[0].id)
        await subject.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        #expect(subject.draft?.exercises.first?.sets.map(\.weightKg) == [2, 2, nil])
        subject.addWorkSet(exerciseID: exercise.id)
        #expect(subject.draft?.exercises.first?.sets.count == 4)
    }

    @Test func repStepsStayBetweenOneAndAHundred() async throws {
        let subject = model(nil)
        subject.startFree()
        subject.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(rowJSON.utf8)))
        await subject.settlePrefill()
        let exercise = try #require(subject.draft?.exercises.first)
        let set = exercise.sets[0]
        subject.setReps(1, exerciseID: exercise.id, setID: set.id)
        subject.stepReps(by: -1, exerciseID: exercise.id, setID: set.id)
        #expect(subject.draft?.exercises.first?.sets[0].reps == 1)
        subject.stepReps(by: 1, exerciseID: exercise.id, setID: set.id)
        #expect(subject.draft?.exercises.first?.sets[0].reps == 2)
        subject.setReps(100, exerciseID: exercise.id, setID: set.id)
        subject.stepReps(by: 1, exerciseID: exercise.id, setID: set.id)
        #expect(subject.draft?.exercises.first?.sets[0].reps == 100)
    }
}
