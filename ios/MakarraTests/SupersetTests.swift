import Foundation
import Testing
@testable import Makarra

private let start = Date(timeIntervalSince1970: 1_796_000_000)
private let validToken = "ft_" + String(repeating: "s", count: 43)

private func planSet(_ id: String, rest: Int) -> String {
    #"{"id":"\#(id)","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":\#(rest),"duration_s":null,"distance_m":null,"level":null,"warmup":false}"#
}

private func entry(_ id: String, _ exercise: String, _ german: String, superset: String, sets: [String]) -> String {
    #"{"id":"\#(id)","exercise_id":"\#(exercise)","exercise_name":"\#(exercise)","exercise_name_de":"\#(german)","position":1,"notes":null,"superset":\#(superset),"warmup_sets":[],"sets":[\#(sets.joined(separator: ","))]}"#
}

/// Bankdrücken and Rudern as superset 1, two rounds; the round rests 120 after A, 150 after B.
private let planJSON = #"{"id":"p1","client_request_id":null,"planned_on":"2026-12-02","title":"Oberkörper","notes":null,"status":"planned","session_id":null,"exercises":["#
    + entry("pe1", "bench", "Bankdrücken", superset: "1", sets: [planSet("a1", rest: 120), planSet("a2", rest: 120)]) + ","
    + entry("pe2", "row", "Rudern", superset: "1", sets: [planSet("b1", rest: 150), planSet("b2", rest: 150)])
    + #"],"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}"#

private final class MemoryDraftStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) { stored = draft }
}

private final class RecordingNotifier: RestNotifier, @unchecked Sendable {
    var scheduled: [String] = []
    var ends: [Date] = []
    var cancels = 0
    func schedule(at date: Date, title: String, body: String) async {
        scheduled.append(body)
        ends.append(date)
    }
    func cancel() async { cancels += 1 }
}

@MainActor
private struct NoActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {}
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    func token() throws(TokenStoreError) -> String? { validToken }
    func save(_ token: String) throws(TokenStoreError) {}
    func delete() throws(TokenStoreError) {}
}

private struct NoTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) { throw URLError(.notConnectedToInternet) }
}

@MainActor
private final class Rig {
    let notifier = RecordingNotifier()
    let feedback = RecordingRestFeedback()
    var announced: [String] = []
    lazy var model: TrainingModel = {
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: NoTransport(), tokens: tokens) }
        return TrainingModel(
            app: login, store: MemoryDraftStore(), notifier: notifier, activity: NoActivity(), now: { start }, defaultRest: { 90 },
            session: FakeWorkoutSession(), feedback: feedback, cues: { RestCues(gong: true, haptic: true) }, warmups: { false },
            announce: { [unowned self] in self.announced.append($0) }, sleep: { _ in }
        )
    }()

    func started() throws -> WorkoutDraft {
        model.start(plan: try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8)))
        return try #require(model.draft)
    }

    func check(_ exercise: Int, _ set: Int) async throws {
        let draft = try #require(model.draft)
        await model.toggleSet(exerciseID: draft.exercises[exercise].id, setID: draft.exercises[exercise].sets[set].id)
    }
}

@MainActor
@Suite("Supersets in the live workout")
struct SupersetTrainingTests {
    @Test func a1EndsARunningRestWithoutBellOrGongAndAnnouncesB1() async throws {
        let rig = Rig()
        _ = try rig.started()
        try await rig.check(0, 0)
        #expect(rig.model.draft?.rest.endsAt == nil)
        #expect(rig.notifier.scheduled.isEmpty)
        #expect(rig.notifier.cancels == 1)
        #expect(rig.announced == ["Weiter mit B1 Rudern"])
        await rig.model.settleRest()
        #expect(rig.feedback.played.isEmpty)
    }

    @Test func b1ClosesTheRoundWithItsRestAndNamesA2() async throws {
        let rig = Rig()
        _ = try rig.started()
        try await rig.check(0, 0)
        try await rig.check(1, 0)
        // The rig's sleep returns at once, so the rest has already run out; the bell holds its end.
        #expect(rig.notifier.ends == [start.addingTimeInterval(150)])
        #expect(rig.notifier.scheduled == ["A2 Bankdrücken"])
        await rig.model.settleRest()
        #expect(rig.feedback.played.count == 1)
    }

    @Test func theActivityAndAccessoryNameTheNextMember() async throws {
        let rig = Rig()
        _ = try rig.started()
        try await rig.check(0, 0)
        let draft = try #require(rig.model.draft)
        #expect(draft.activityState.nextLabel == "B1")
        #expect(draft.activityState.exerciseName == "Rudern")
        #expect(WorkoutAccessoryContent(draft: draft, now: start).title == "B1 Rudern")
    }

    @Test func plainExercisesKeepNoLabel() throws {
        var draft = try Rig().started()
        draft.unlink(exerciseID: draft.exercises[0].id)
        #expect(draft.activityState.nextLabel == nil)
        #expect(draft.exercises.map(\.superset) == [nil, nil])
        #expect(draft.exercises[0].label(of: draft.exercises[0].sets[0], letter: draft.letter(of: draft.exercises[0])) == "Satz 1")
    }

    @Test func linkingAndSavingSendTheGroup() throws {
        var draft = try Rig().started()
        draft.unlink(exerciseID: draft.exercises[0].id)
        draft.link(exerciseID: draft.exercises[0].id)
        #expect(draft.letter(of: draft.exercises[1]) == "B")
        draft.exercises[0].sets[0].done = true
        draft.exercises[1].sets[0].done = true
        guard case .strength(_, _, _, let logged) = try #require(draft.newWorkout()) else {
            Issue.record("expected strength")
            return
        }
        #expect(logged.map(\.superset) == [1, 1])
    }

    @Test func aDraftSavedBeforeSupersetsStillLoads() throws {
        var draft = try Rig().started()
        draft.unlink(exerciseID: draft.exercises[0].id)
        let json = String(decoding: try MakarraJSON.encode(draft), as: UTF8.self)
        #expect(!json.contains("superset"))
        let loaded = try MakarraJSON.decode(WorkoutDraft.self, from: Data(json.utf8))
        #expect(loaded.exercises.map(\.superset) == [nil, nil])
    }
}

@Suite("Supersets on the wire")
struct SupersetDecodingTests {
    @Test func decodesTheNumberAndAWorkerWithoutItAsNone() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8))
        #expect(plan.exercises.map(\.superset) == [1, 1])

        let old = planJSON.replacingOccurrences(of: #""superset":1,"#, with: "")
        #expect(try MakarraJSON.decode(Plan.self, from: Data(old.utf8)).exercises.map(\.superset) == [nil, nil])
    }

    @Test func refusesANumberOfTheWrongType() {
        let broken = planJSON.replacingOccurrences(of: #""superset":1"#, with: #""superset":"A""#)
        #expect(throws: MalformedPayload.self) { try MakarraJSON.decode(Plan.self, from: Data(broken.utf8)) }
    }

    @Test func aPlanFromATemplateKeepsTheGroupAndSendsIt() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8))
        var draft = PlanDraft.empty(requestID: "app-x")
        draft.items = plan.exercises.map { exercise in
            PlanItem(exerciseID: exercise.exerciseID, name: exercise.displayName, targets: .strength([.init(reps: 8, weightKg: 60, restSeconds: 120)]))
                .grouped(exercise.superset)
        }
        #expect(draft.letter(of: draft.items[1]) == "B")
        draft.unlink(draft.items[0])
        #expect(draft.items.map(\.body).map(\.superset) == [nil, nil])
        draft.link(draft.items[0])
        #expect(draft.items.map(\.body).map(\.superset) == [1, 1])
    }
}
