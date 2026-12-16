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

    var syncIdentifiers: [String] = []

    func finish(at date: Date, syncIdentifier: String) async -> Bool {
        finished.append(date)
        syncIdentifiers.append(syncIdentifier)
        return true
    }

    func discard() async { discards += 1 }
    func recover() async -> Bool { recovers }
}

/// The watch app as the phone sees it: available or not, and whether its session mirrors.
@MainActor
final class FakeWatchStarter: WatchWorkoutStarter {
    var isAvailable: Bool
    var mirrors: Bool
    var starts = 0

    init(available: Bool = false, mirrors: Bool = true) {
        isAvailable = available
        self.mirrors = mirrors
    }

    func start() async -> Bool {
        starts += 1
        return mirrors
    }
}

/// Records what the phone tells the watch.
@MainActor
final class RecordingMirror: WatchMirror {
    var synced: [WorkoutDraft?] = []
    var endings: [WatchEnding] = []
    func sync(_ draft: WorkoutDraft?) { synced.append(draft) }
    func end(_ ending: WatchEnding) { endings.append(ending) }
}

@MainActor
final class RecordingRestFeedback: RestFeedback {
    var played: [RestCues] = []
    func play(_ cues: RestCues) async { played.append(cues) }
}

private final class StrengthHealth: HealthStore, @unchecked Sendable {
    var strength: [(Date, Date)] = []
    var syncIdentifiers: [String] = []
    var isAvailable: Bool { true }
    func requestAccess(_ scope: HealthScope) async -> Bool { true }
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { .notAsked }
    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> { HealthBatch(items: [], anchor: Data()) }
    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> { HealthBatch(items: [], anchor: Data()) }
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> { HealthBatch(items: [], anchor: Data()) }
    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws { strength.append((start, end)); syncIdentifiers.append(syncIdentifier) }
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
    let mirror: RecordingMirror
}

@MainActor
private func rig(
    suite: String,
    connected: Bool = true,
    session: FakeWorkoutSession = FakeWorkoutSession(),
    store: MemoryDraftStore = MemoryDraftStore(),
    cues: RestCues = RestCues(gong: true, haptic: true),
    clock: Clock = Clock(),
    watch: FakeWatchStarter = FakeWatchStarter(),
    transport: any HTTPTransport = SavingTransport(),
    sleep: @escaping @Sendable (Duration) async throws -> Void = { _ in }
) async throws -> Rig {
    let defaults = try #require(UserDefaults(suiteName: suite))
    defaults.removePersistentDomain(forName: suite)
    let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
    let health = StrengthHealth()
    let sync = HealthSync(app: login, store: health, defaults: defaults, now: { start })
    if connected {
        _ = await sync.connect(.workouts)
    }
    let feedback = RecordingRestFeedback()
    let mirror = RecordingMirror()
    let model = TrainingModel(
        app: login, store: store, notifier: SilentNotifier(), activity: NoActivity(), now: { clock.now }, defaultRest: { 90 },
        health: sync, session: session, feedback: feedback, cues: { cues }, sleep: sleep, watch: mirror, watchStarter: watch
    )
    await model.settleSession()
    return Rig(model: model, session: session, feedback: feedback, health: health, mirror: mirror)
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

    /// The set adjuster edits the next set while the rest runs; the cue still plays once at its end.
    @Test func editsDuringTheRestKeepItsCue() async throws {
        let rig = try await rig(suite: "cue-edits", sleep: { _ in try await Task.sleep(for: .milliseconds(200)) })
        let exercise = try startWorkout(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        let end = try #require(rig.model.draft?.rest.endsAt)
        let next = exercise.sets[1].id
        rig.model.stepWeight(by: WeightInput.step, exerciseID: exercise.id, setID: next)
        rig.model.stepReps(by: 1, exerciseID: exercise.id, setID: next)
        rig.model.copyPrevious(exerciseID: exercise.id, setID: next)
        #expect(rig.model.draft?.rest.endsAt == end)
        await rig.model.settleRest()
        #expect(rig.feedback.played == [RestCues(gong: true, haptic: true)])
        #expect(rig.model.draft?.rest.endsAt == nil)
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

    /// Issue #93: Start counts up, the planned duration gongs once, Stopp writes the real time.
    @Test func startCountsUpGongsAtThePlannedDurationAndStoppWritesTheRealTime() async throws {
        let clock = Clock()
        let rig = try await rig(suite: "cardio-stopwatch", clock: clock)
        let exercise = try cardioStarter(rig.model)
        let setID = exercise.sets[0].id
        rig.model.setInterval(CardioInterval(durationS: 330, level: 3, distanceM: nil), exerciseID: exercise.id, setID: setID)
        await rig.model.startStopwatch(exerciseID: exercise.id, setID: setID)
        let running = try #require(rig.model.draft?.stopwatch)
        #expect(running.startedAt == start && running.targetS == 330)
        #expect(rig.model.draft?.rest.endsAt == nil)
        #expect(rig.model.draft?.activityState.stopwatchStartedAt == start)
        await rig.model.settleStopwatch()
        #expect(rig.feedback.played == [RestCues(gong: true, haptic: true)])
        #expect(rig.model.draft?.stopwatch?.cued == true)

        clock.now = start.addingTimeInterval(372)
        await rig.model.stopStopwatch()
        let set = try #require(rig.model.draft?.exercises.first?.sets.first)
        #expect(set.done && set.cardio?.durationS == 372 && set.cardio?.level == 3)
        #expect(rig.model.draft?.stopwatch == nil)
        #expect(rig.feedback.played.count == 1)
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

/// Fails every request, like a gym without signal.
private struct OfflineTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) { throw URLError(.notConnectedToInternet) }
}

/// ADR-014: one Health recorder per workout, and the watch saves only after the server did.
@MainActor
struct HealthRecorderTests {
    @Test func withoutHealthNobodyRecords() async throws {
        let watch = FakeWatchStarter(available: true)
        let rig = try await rig(suite: "recorder-off", connected: false, watch: watch)
        rig.model.startFree()
        await rig.model.settleSession()
        #expect(rig.model.draft?.recorder == .off)
        #expect(watch.starts == 0 && rig.session.started.isEmpty)
    }

    @Test func withoutAWatchAppThePhoneRecordsAsBefore() async throws {
        let watch = FakeWatchStarter(available: false)
        let rig = try await rig(suite: "recorder-phone", watch: watch)
        rig.model.startFree()
        await rig.model.settleSession()
        #expect(rig.model.draft?.recorder == .phone)
        #expect(watch.starts == 0)
        #expect(rig.session.started == [start])
    }

    @Test func aMirroringWatchRecordsAndThePhoneStartsNoSession() async throws {
        let watch = FakeWatchStarter(available: true, mirrors: true)
        let rig = try await rig(suite: "recorder-watch", watch: watch)
        rig.model.startFree()
        await rig.model.settleSession()
        #expect(rig.model.draft?.recorder == .watch)
        #expect(watch.starts == 1)
        #expect(rig.session.started.isEmpty)
    }

    @Test func aWatchThatDoesNotMirrorInTimeFallsBackToThePhoneAtTheDraftStart() async throws {
        let watch = FakeWatchStarter(available: true, mirrors: false)
        let clock = Clock()
        let rig = try await rig(suite: "recorder-fallback", clock: clock, watch: watch)
        rig.model.startFree()
        clock.now = start.addingTimeInterval(8)
        await rig.model.settleSession()
        #expect(rig.model.draft?.recorder == .phone)
        #expect(rig.session.started == [start])
        // The watch hears `.phone` and drops a late session.
        #expect(rig.mirror.synced.last??.recorder == .phone)
    }

    @Test func withTheWatchRecordingFinishTellsItToSaveAndThePhoneWritesNothing() async throws {
        let clock = Clock()
        let rig = try await rig(suite: "recorder-finish", clock: clock, watch: FakeWatchStarter(available: true))
        let exercise = try startWorkout(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        let id = try #require(rig.model.draft?.clientRequestID)
        clock.now = start.addingTimeInterval(3600)
        await rig.model.finish()
        #expect(rig.model.draft == nil)
        #expect(rig.mirror.endings == [WatchEnding(clientRequestID: id, outcome: .saved, at: clock.now)])
        #expect(rig.session.finished.isEmpty)
        #expect(rig.health.strength.isEmpty)
    }

    @Test func aFailedPostSendsNoSaveAndARetrySendsOne() async throws {
        let rig = try await rig(suite: "recorder-retry", watch: FakeWatchStarter(available: true), transport: OfflineTransport())
        let exercise = try startWorkout(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await rig.model.finish()
        await rig.model.finish()
        #expect(rig.model.draft != nil)
        #expect(rig.model.finishError != nil)
        #expect(rig.mirror.endings.isEmpty)
    }

    @Test func discardTellsTheWatchToDiscard() async throws {
        let rig = try await rig(suite: "recorder-discard", watch: FakeWatchStarter(available: true))
        rig.model.startFree()
        let id = try #require(rig.model.draft?.clientRequestID)
        await rig.model.discard()
        #expect(rig.mirror.endings == [WatchEnding(clientRequestID: id, outcome: .discarded, at: start)])
        #expect(rig.session.discards == 0)
    }

    @Test func thePhoneSavesUnderTheClientRequestID() async throws {
        let rig = try await rig(suite: "recorder-sync-id")
        let exercise = try startWorkout(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        let id = try #require(rig.model.draft?.clientRequestID)
        await rig.model.finish()
        #expect(rig.session.syncIdentifiers == [id])
        #expect(rig.mirror.endings.isEmpty)
    }

    @Test func theExportSavesUnderTheClientRequestID() async throws {
        let session = FakeWorkoutSession()
        session.starts = false
        let clock = Clock()
        let rig = try await rig(suite: "recorder-export-id", session: session, clock: clock)
        let exercise = try startWorkout(rig.model)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        let id = try #require(rig.model.draft?.clientRequestID)
        clock.now = start.addingTimeInterval(600)
        await rig.model.finish()
        #expect(rig.health.syncIdentifiers == [id])
    }

    @Test func whileTheWatchRecordsThePhoneKeepsTheGongButNotTheHaptic() async throws {
        let rig = try await rig(suite: "recorder-cues", watch: FakeWatchStarter(available: true))
        let exercise = try startWorkout(rig.model)
        await rig.model.settleSession()
        await rig.model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await rig.model.settleRest()
        #expect(rig.feedback.played == [RestCues(gong: true, haptic: false)])
    }

    @Test func anOldDraftWithoutRecorderLoadsAndActsAsPhone() async throws {
        let store = MemoryDraftStore()
        let first = try await rig(suite: "recorder-old-a", store: store)
        _ = try startWorkout(first.model)
        var old = try #require(store.stored)
        old.recorder = nil
        let json = try MakarraJSON.encode(old)
        #expect(!String(decoding: json, as: UTF8.self).contains("recorder"))
        store.stored = try MakarraJSON.decode(WorkoutDraft.self, from: json)
        let relaunched = try await rig(suite: "recorder-old-b", store: store)
        #expect(relaunched.model.draft?.watchSnapshot.recorder == .phone)
    }
}

private let plankJSON = #"{"id":"plank","user_id":null,"name":"Plank","muscle_group":"core","kind":"strength","video_url":null,"name_de":"Unterarmstütz","instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-12-01T00:00:00.000Z","measure":"time"}"#

/// ADR-016 and issue #93: a time set runs on the stopwatch and Stopp writes the seconds held.
@MainActor
struct TimeSetStopwatchTests {
    private func plank(_ model: TrainingModel) throws -> WorkoutDraft.DraftExercise {
        model.startFree()
        model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(plankJSON.utf8)))
        return try #require(model.draft?.exercises.first)
    }

    @Test func aTimeExerciseStartsWithThreeThirtySecondHolds() async throws {
        let rig = try await rig(suite: "time-new")
        let exercise = try plank(rig.model)
        #expect(exercise.sets.map(\.hold) == [30, 30, 30])
        #expect(exercise.isTimed && !exercise.isCardio)
        rig.model.setHold(45, exerciseID: exercise.id, setID: exercise.sets[0].id)
        #expect(rig.model.draft?.exercises.first?.sets.first?.hold == 45)
    }

    @Test func stoppWritesTheSecondsChecksTheSetOffAndStartsTheRest() async throws {
        let clock = Clock()
        let rig = try await rig(suite: "time-stop", clock: clock)
        let exercise = try plank(rig.model)
        let setID = exercise.sets[0].id
        rig.model.setWeight(10, exerciseID: exercise.id, setID: setID)
        await rig.model.startStopwatch(exerciseID: exercise.id, setID: setID)
        #expect(rig.model.draft?.stopwatch?.targetS == 30)
        clock.now = start.addingTimeInterval(52)
        await rig.model.toggleSet(exerciseID: exercise.id, setID: setID)
        let set = try #require(rig.model.draft?.exercises.first?.sets.first)
        #expect(set.done && set.hold == 52 && set.reps == 1 && set.weightKg == 10)
        #expect(rig.model.draft?.rest.endsAt == clock.now.addingTimeInterval(90))
        let body = try #require(rig.model.draft?.newWorkout())
        guard case .strength(_, _, _, let exercises) = body else { Issue.record("expected strength"); return }
        #expect(exercises.first?.sets == [RatedSet(.hold(seconds: 52, weightKg: 10))])
    }

    @Test func theTargetGongsOnceAndTheStopwatchKeepsCounting() async throws {
        let rig = try await rig(suite: "time-gong")
        let exercise = try plank(rig.model)
        await rig.model.startStopwatch(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await rig.model.settleStopwatch()
        #expect(rig.feedback.played == [RestCues(gong: true, haptic: true)])
        #expect(rig.model.draft?.stopwatch?.cued == true)
        await rig.model.stopwatchReached(startedAt: start)
        #expect(rig.feedback.played.count == 1)
    }

    @Test func onlyOneStopwatchRunsAndARepSetHasNone() async throws {
        let rig = try await rig(suite: "time-one")
        let exercise = try plank(rig.model)
        await rig.model.startStopwatch(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await rig.model.startStopwatch(exerciseID: exercise.id, setID: exercise.sets[1].id)
        #expect(rig.model.draft?.stopwatch?.setID == exercise.sets[0].id)
        var draft = try #require(rig.model.draft)
        draft.stopwatch = nil
        let rows = WorkoutDraft.DraftSet(id: UUID(), reps: 8, weightKg: 60, restSeconds: 90, done: false)
        draft.exercises[0].sets.append(rows)
        let started = draft.startStopwatch(exerciseID: exercise.id, setID: rows.id, now: start)
        #expect(!started)
    }

    @Test func theLiveActivityCountsTheStopwatchUp() async throws {
        let rig = try await rig(suite: "time-activity")
        let exercise = try plank(rig.model)
        await rig.model.startStopwatch(exerciseID: exercise.id, setID: exercise.sets[0].id)
        let state = try #require(rig.model.draft?.activityState)
        #expect(state.stopwatchStartedAt == start)
        #expect(state.stopwatchTargetS == 30)
        #expect(state.stopwatchRange == start...start.addingTimeInterval(36_000))
        #expect(state.exerciseName == "Unterarmstütz")
    }

    @Test func noWarmupRampForAHoldButAHalfHoldByHand() async throws {
        let rig = try await rig(suite: "time-warmup")
        let exercise = try plank(rig.model)
        var draft = try #require(rig.model.draft)
        let suggested = draft.suggestWarmups(exerciseID: exercise.id)
        #expect(!suggested)
        draft.addWarmupSet(exerciseID: exercise.id)
        #expect(draft.exercises[0].sets.first?.isWarmup == true)
        #expect(draft.exercises[0].sets.first?.hold == 15)
    }
}
