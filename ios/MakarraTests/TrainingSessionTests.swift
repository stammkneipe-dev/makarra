import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "e", count: 43)
private let start = Date(timeIntervalSince1970: 1_796_000_000)

private let exerciseJSON = #"{"id":"row","user_id":null,"name":"Row","muscle_group":"back","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-12-01T00:00:00.000Z"}"#

private let rowingJSON = #"{"id":"rowing-machine","user_id":null,"name":"Rowing Machine","muscle_group":"cardio","kind":"cardio","video_url":null,"name_de":"Rudergerät","instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-12-02T00:00:00.000Z"}"#

private let workoutJSON = #"""
{"id":"w1","client_request_id":"app-x","performed_on":"2026-12-02","type":"strength","notes":null,"exercises":[],
 "created_at":"2026-12-02T18:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
"""#

/// The Health workout session as a record of calls. `starts` and `recovers` set the answers.
@MainActor
final class FakeWorkoutSession: WorkoutSessionController {
    var starts = true
    var recovers = false
    var started: [Date] = []
    var finished: [Date] = []
    var discards = 0

    func start(at date: Date) async -> Bool {
        started.append(date)
        return starts
    }

    func finish(at date: Date) async -> Bool {
        finished.append(date)
        return true
    }

    func discard() async { discards += 1 }
    func recover() async -> Bool { recovers }
}

@MainActor
final class RecordingRestFeedback: RestFeedback {
    var played: [RestCues] = []
    func play(_ cues: RestCues) async { played.append(cues) }
}

private final class StrengthHealth: HealthStore, @unchecked Sendable {
    var strength: [(Date, Date)] = []
    var isAvailable: Bool { true }
    func requestAccess(_ scope: HealthScope) async -> Bool { true }
    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> { HealthBatch(items: [], anchor: Data()) }
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> { HealthBatch(items: [], anchor: Data()) }
    func saveStrength(start: Date, end: Date) async throws { strength.append((start, end)) }
    func saveWeight(kg: Double, at date: Date) async throws {}
}

private final class MemoryDraftStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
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

/// Saves every workout and returns no plans.
private struct SavingTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let body = request.httpMethod == "POST" ? workoutJSON : #"{"plans":[]}"#
        guard let url = request.url, let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)
        else { throw URLError(.badURL) }
        return (Data(body.utf8), response)
    }
}

/// A clock tests can move.
private final class Clock: @unchecked Sendable {
    var now = start
}

private struct Rig {
    let model: TrainingModel
    let session: FakeWorkoutSession
    let feedback: RecordingRestFeedback
    let health: StrengthHealth
}

@MainActor
private func rig(
    suite: String,
    connected: Bool = true,
    session: FakeWorkoutSession = FakeWorkoutSession(),
    store: MemoryDraftStore = MemoryDraftStore(),
    cues: RestCues = RestCues(gong: true, haptic: true),
    clock: Clock = Clock(),
    sleep: @escaping @Sendable (Duration) async throws -> Void = { _ in }
) async throws -> Rig {
    let defaults = try #require(UserDefaults(suiteName: suite))
    defaults.removePersistentDomain(forName: suite)
    let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: SavingTransport(), tokens: tokens) }
    let health = StrengthHealth()
    let sync = HealthSync(app: login, store: health, defaults: defaults, now: { start })
    if connected {
        _ = await sync.connect(.workouts)
    }
    let feedback = RecordingRestFeedback()
    let model = TrainingModel(
        app: login, store: store, notifier: SilentNotifier(), activity: NoActivity(), now: { clock.now }, defaultRest: { 90 },
        health: sync, session: session, feedback: feedback, cues: { cues }, sleep: sleep
    )
    await model.settleSession()
    return Rig(model: model, session: session, feedback: feedback, health: health)
}

/// Starts a free workout with one exercise of three sets.
@MainActor
private func startWorkout(_ model: TrainingModel) throws -> WorkoutDraft.DraftExercise {
    model.startFree()
    model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(exerciseJSON.utf8)))
    return try #require(model.draft?.exercises.first)
}

@MainActor
struct WorkoutSessionTests {
    @Test func startsASessionOnlyWhenHealthWorkoutsAreConnected() async throws {
        let off = try await rig(suite: "session-off", connected: false)
        off.model.startFree()
        await off.model.settleSession()
        #expect(off.session.started.isEmpty)

        let on = try await rig(suite: "session-on")
        on.model.startFree()
        await on.model.settleSession()
        #expect(on.session.started == [start])
    }

    @Test func finishSavesThroughTheSessionAndSkipsTheExport() async throws {
        let clock = Clock()
        let rig = try await rig(suite: "session-finish", clock: clock)
        let exercise = try startWorkout(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        clock.now = start.addingTimeInterval(3600)
        await rig.model.finish()
        #expect(rig.model.draft == nil)
        #expect(rig.session.finished == [clock.now])
        #expect(rig.health.strength.isEmpty)
    }

    @Test func discardEndsTheSessionWithoutSaving() async throws {
        let rig = try await rig(suite: "session-discard")
        rig.model.startFree()
        await rig.model.discard()
        #expect(rig.session.discards == 1)
        #expect(rig.session.finished.isEmpty)
        #expect(rig.health.strength.isEmpty)
    }

    @Test func withoutASessionTheExportStillWritesTheWorkout() async throws {
        let session = FakeWorkoutSession()
        session.starts = false
        let clock = Clock()
        let rig = try await rig(suite: "session-refused", session: session, clock: clock)
        let exercise = try startWorkout(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        clock.now = start.addingTimeInterval(3600)
        await rig.model.finish()
        #expect(rig.session.finished.isEmpty)
        #expect(rig.health.strength.map(\.0) == [start])
        #expect(rig.health.strength.map(\.1) == [clock.now])
    }

    @Test func aRecoveredSessionWithoutADraftEndsUnsaved() async throws {
        let session = FakeWorkoutSession()
        session.recovers = true
        let rig = try await rig(suite: "session-orphan", session: session)
        #expect(rig.session.discards == 1)
        #expect(rig.session.finished.isEmpty)
    }

    @Test func aRecoveredSessionFinishesTheSavedDraft() async throws {
        let store = MemoryDraftStore()
        let first = try await rig(suite: "session-recover-a", store: store)
        let exercise = try startWorkout(first.model)
        await first.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)

        let session = FakeWorkoutSession()
        session.recovers = true
        let clock = Clock()
        clock.now = start.addingTimeInterval(3600)
        let relaunched = try await rig(suite: "session-recover-b", session: session, store: store, clock: clock)
        #expect(relaunched.model.draft != nil)
        #expect(session.discards == 0)
        await relaunched.model.finish()
        #expect(session.finished == [clock.now])
        #expect(relaunched.health.strength.isEmpty)
    }
}

@MainActor
struct RestFeedbackTests {
    @Test func playsOncePerFinishedRest() async throws {
        let rig = try await rig(suite: "cue-once")
        let exercise = try startWorkout(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        let end = try #require(rig.model.draft?.rest.endsAt)
        await rig.model.settleRest()
        #expect(rig.feedback.played == [RestCues(gong: true, haptic: true)])
        #expect(rig.model.draft?.rest.endsAt == nil)

        await rig.model.restElapsed(endingAt: end)
        #expect(rig.feedback.played.count == 1)

        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[1].id)
        await rig.model.settleRest()
        #expect(rig.feedback.played.count == 2)
    }

    @Test func staysQuietWhenTheRestIsSkipped() async throws {
        let rig = try await rig(suite: "cue-skip", sleep: { try await Task.sleep(for: $0) })
        let exercise = try startWorkout(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await rig.model.skipRest()
        await rig.model.settleRest()
        #expect(rig.feedback.played.isEmpty)
    }

    @Test func respectsTheSwitches() async throws {
        let off = try await rig(suite: "cue-off", cues: RestCues(gong: false, haptic: false))
        let first = try startWorkout(off.model)
        await off.model.toggleSet(exerciseID: first.id, setID: first.sets[0].id)
        await off.model.settleRest()
        #expect(off.feedback.played.isEmpty)

        let gongOnly = try await rig(suite: "cue-gong", cues: RestCues(gong: true, haptic: false))
        let second = try startWorkout(gongOnly.model)
        await gongOnly.model.toggleSet(exerciseID: second.id, setID: second.sets[0].id)
        await gongOnly.model.settleRest()
        #expect(gongOnly.feedback.played == [RestCues(gong: true, haptic: false)])
    }

    @Test func staysQuietForARestThatEndedWhileTheAppWasSuspended() async throws {
        let clock = Clock()
        let rig = try await rig(suite: "cue-late", clock: clock, sleep: { _ in clock.now = start.addingTimeInterval(600) })
        let exercise = try startWorkout(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await rig.model.settleRest()
        #expect(rig.model.draft?.rest.endsAt == nil)
        #expect(rig.feedback.played.isEmpty)
    }

    @Test func bothSwitchesDefaultOn() throws {
        let defaults = try #require(UserDefaults(suiteName: "cue-preference"))
        defaults.removePersistentDomain(forName: "cue-preference")
        #expect(RestCuePreference.cues(in: defaults) == RestCues(gong: true, haptic: true))
        defaults.set(false, forKey: RestCuePreference.gongKey)
        #expect(RestCuePreference.cues(in: defaults) == RestCues(gong: false, haptic: true))
        defaults.removePersistentDomain(forName: "cue-preference")
    }

    @Test func theGongIsShortAndStaysInRange() throws {
        let buffer = try #require(RestGong.makeBuffer())
        #expect(Double(buffer.frameLength) / buffer.format.sampleRate == RestGong.duration)
        let samples = try #require(buffer.floatChannelData?[0])
        let peak = (0..<Int(buffer.frameLength)).map { abs(samples[$0]) }.max() ?? 0
        #expect(peak > 0.3 && peak <= 1)
        #expect(abs(samples[Int(buffer.frameLength) - 1]) < 0.001)
    }
}

@MainActor
struct CardioCountdownTests {
    private func cardioStarter(_ model: TrainingModel) throws -> WorkoutDraft.DraftExercise {
        model.startFree()
        model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(rowingJSON.utf8)))
        return try #require(model.draft?.exercises.first)
    }

    @Test func aNewCardioEntryStartsWithOneFiveMinuteSet() async throws {
        let rig = try await rig(suite: "cardio-new")
        let exercise = try cardioStarter(rig.model)
        #expect(exercise.sets.count == 1)
        #expect(exercise.sets[0].cardio == CardioInterval(durationS: 300, level: nil, distanceM: nil))
    }

    @Test func checkingOffStartsACountdownOverTheDurationAndRingsAtItsEnd() async throws {
        let rig = try await rig(suite: "cardio-countdown")
        let exercise = try cardioStarter(rig.model)
        rig.model.setInterval(CardioInterval(durationS: 330, level: 3, distanceM: nil), exerciseID: exercise.id, setID: exercise.sets[0].id)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        let rest = try #require(rig.model.draft?.rest)
        #expect(rest.isInterval)
        #expect(rest.endsAt == start.addingTimeInterval(330))
        #expect(rig.model.draft?.activityState.interval == true)
        await rig.model.settleRest()
        #expect(rig.feedback.played == [RestCues(gong: true, haptic: true)])
        #expect(rig.model.draft?.rest.endsAt == nil)
    }

    @Test func theExportCoversTheCardioTime() async throws {
        let session = FakeWorkoutSession()
        session.starts = false
        let clock = Clock()
        let rig = try await rig(suite: "cardio-export", session: session, clock: clock)
        let exercise = try cardioStarter(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        clock.now = start.addingTimeInterval(600)
        await rig.model.finish()
        let saved = try #require(rig.health.strength.first)
        #expect(saved.0 == start)
        #expect(saved.1.timeIntervalSince(saved.0) >= 300)
    }

    @Test func anOldDraftWithoutAStartStillSpansItsCardio() {
        let end = start.addingTimeInterval(3600)
        #expect(TrainingModel.exportStart(startedAt: nil, end: end, cardioSeconds: 300) == end.addingTimeInterval(-300))
        #expect(TrainingModel.exportStart(startedAt: start, end: end, cardioSeconds: 300) == start)
    }
}
