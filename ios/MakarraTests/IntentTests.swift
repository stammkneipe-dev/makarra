import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "e", count: 43)
// 2026-11-30 01:53 in Berlin.
private let now = Date(timeIntervalSince1970: 1_796_000_000)
private let weighInJSON = #"{"id":"bw1","measured_on":"2026-11-30","weight_kg":78.4,"notes":null,"created_at":"2026-11-30T07:00:00.000Z"}"#
private let takenJSON = #"{"error":{"code":"conflict","message":"A weigh-in exists for this date.","details":{"id":"bw0","reason":"date_taken"}}}"#
private let catalogJSON = #"""
{"exercises":[
 {"id":"bench","user_id":null,"name":"Barbell Bench Press","muscle_group":"chest","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-11-01T00:00:00.000Z"},
 {"id":"row","user_id":null,"name":"Seated Cable Row","muscle_group":"back","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-11-01T00:00:00.000Z"},
 {"id":"zwift","user_id":null,"name":"Indoor Ride","muscle_group":"legs","kind":"bike","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-11-01T00:00:00.000Z"}]}
"""#

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String?
    init(_ stored: String?) { self.stored = stored }
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// Replies in order and keeps every request.
private final class ScriptTransport: HTTPTransport, @unchecked Sendable {
    var replies: [(Int, String)]
    var requests: [URLRequest] = []
    private let lock = NSLock()

    init(_ replies: [(Int, String)]) { self.replies = replies }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let reply = lock.withLock { () -> (Int, String)? in
            requests.append(request)
            return replies.isEmpty ? nil : replies.removeFirst()
        }
        guard let (status, body) = reply, let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }
}

@MainActor
private func quickLog(
    _ transport: ScriptTransport,
    token: String? = validToken,
    onSaved: (@MainActor (_ kg: Double, _ measuredAt: Date) async -> Void)? = { _, _ in }
) -> QuickLog {
    let login = LoginState(vault: MemoryVault(token)) { tokens in APIClient(transport: transport, tokens: tokens) }
    return QuickLog(app: login, now: { now }, onSaved: onSaved)
}

@MainActor
private final class SavedSideEffect {
    var calls: [(kg: Double, at: Date)] = []
}

private func body(_ request: URLRequest?) throws -> [String: Any] {
    let data = try #require(request?.httpBody)
    return try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
}

@MainActor
struct IntentTests {
    @Test func logWeightSendsTheWiegenSheetBody() async throws {
        let transport = ScriptTransport([(201, weighInJSON)])
        let outcome = await quickLog(transport).logWeight(78.44, on: nil)
        #expect(outcome == .saved(kg: 78.4, on: try #require(CalendarDate("2026-11-30"))))
        #expect(outcome.spoken(now: now) == "\(LogFormat.kg(78.4)) für heute gespeichert.")
        let request = try #require(transport.requests.first)
        #expect(request.httpMethod == "POST")
        #expect(request.url?.path == "/api/bodyweight")
        let sent = try body(request)
        #expect(sent["measured_on"] as? String == "2026-11-30")
        #expect(sent["weight_kg"] as? Double == 78.4)
        #expect(sent.keys.contains("notes"))
    }

    @Test func aTakenDayBecomesASpokenAnswer() async throws {
        let outcome = await quickLog(ScriptTransport([(409, takenJSON)])).logWeight(78.4, on: nil)
        #expect(outcome == .dateTaken(on: try #require(CalendarDate("2026-11-30"))))
        #expect(outcome.spoken(now: now) == "Es gibt schon eine Wiegung für heute. Ändere sie in der App.")
        let later = now.addingTimeInterval(3 * 86_400)
        #expect(outcome.spoken(now: later) == "Es gibt schon eine Wiegung für Montag. Ändere sie in der App.")
    }

    @Test func rejectsAWeightOutsideTheApiRangeWithoutAPost() async {
        let transport = ScriptTransport([])
        #expect(await quickLog(transport).logWeight(301, on: nil) == .outOfRange)
        #expect(transport.requests.isEmpty)
    }

    @Test func savedWeightRunsSharedExportAndWidgetSideEffects() async throws {
        let transport = ScriptTransport([(201, weighInJSON)])
        let effects = SavedSideEffect()
        let outcome = await quickLog(transport, onSaved: { kg, at in effects.calls.append((kg, at)) }).logWeight(78.44, on: nil)
        #expect(outcome == .saved(kg: 78.4, on: try #require(CalendarDate("2026-11-30"))))
        #expect(effects.calls.count == 1)
        #expect(effects.calls.first?.kg == 78.4)
        #expect(effects.calls.first?.at == now)
    }

    @Test func failedWeightSaveDoesNotRunSuccessSideEffects() async throws {
        let transport = ScriptTransport([(409, takenJSON)])
        let effects = SavedSideEffect()
        let outcome = await quickLog(transport, onSaved: { kg, at in effects.calls.append((kg, at)) }).logWeight(78.4, on: nil)
        #expect(outcome == .dateTaken(on: try #require(CalendarDate("2026-11-30"))))
        #expect(effects.calls.isEmpty)
    }

    @Test func everyIntentAsksToSignInWithoutAToken() async {
        let transport = ScriptTransport([])
        let log = quickLog(transport, token: nil)
        let outcome = await log.logWeight(78.4, on: nil)
        #expect(outcome == .signedOut)
        #expect(outcome.spoken() == SignInPrompt.spoken)
        #expect(await log.exercises().isEmpty)
        #expect(transport.requests.isEmpty)
        let router = IntentRouter()
        #expect(router.startWorkout(signedIn: false) == false)
        #expect(router.addEntry(.bike, signedIn: false) == false)
        #expect(router.pending == nil)
    }

    @Test func startWorkoutQueuesTheRequestForTheHeuteTab() {
        let router = IntentRouter()
        #expect(router.startWorkout(signedIn: true))
        #expect(router.pending == .startWorkout)
        #expect(router.pending?.destination == .heute)
    }

    @Test(arguments: Tracker.allCases)
    func addEntryOpensTheBodyPageWithThatTracker(_ tracker: Tracker) {
        let router = IntentRouter()
        #expect(router.addEntry(tracker, signedIn: true))
        #expect(router.pending == .addEntry(tracker))
        #expect(router.pending?.destination == .progress(.body))
    }

    @Test func trackerIntentValuesCoverEveryTracker() {
        #expect(Set(Tracker.caseDisplayRepresentations.keys) == Set(Tracker.allCases))
        #expect(AddEntryIntent(tracker: .bike).tracker == .bike)
    }

    @Test func spotlightGetsOnlyStrengthExercisesAndFiltersByName() async throws {
        let gyms = #"{"gyms":[]}"#
        let all = await quickLog(ScriptTransport([(200, gyms), (200, catalogJSON)])).exercises()
        #expect(all.map(\.id) == ["bench", "row"])
        let plain = ScriptTransport([(200, gyms), (200, catalogJSON)])
        let rows = await quickLog(plain).exercises(matching: "row")
        #expect(rows.map(\.id) == ["row"])
        let plainURL = try #require(plain.requests.last?.url)
        #expect(URLComponents(url: plainURL, resolvingAgainstBaseURL: false)?.queryItems?.contains { $0.name == "gym" } != true)
        let activeGyms = #"{"gyms":[{"id":"g1","name":"Keller","equipment":["dumbbell"],"active":true,"created_at":"2026-12-15T10:00:00.000Z"}]}"#
        let filtered = ScriptTransport([(200, activeGyms), (200, catalogJSON)])
        _ = await quickLog(filtered).exercises()
        let filteredURL = try #require(filtered.requests.last?.url)
        #expect(URLComponents(url: filteredURL, resolvingAgainstBaseURL: false)?.queryItems?.contains(URLQueryItem(name: "gym", value: "active")) == true)
        let entity = ExerciseEntity(try #require(all.first))
        #expect(entity.id == "bench")
        #expect(entity.name == "Barbell Bench Press")
    }

    @Test func skipRestIntentEndsTheRest() async throws {
        var draft = WorkoutDraft.free(performedOn: try #require(CalendarDate("2026-12-02")), clientRequestID: "app-1")
        draft.rest.start(seconds: 90, now: now)
        let box = DraftBox(draft)
        #expect(box.draft.rest.endsAt != nil)
        let previous = RestSkip.handler
        RestSkip.handler = { box.draft.rest.skip() }
        defer { RestSkip.handler = previous }
        _ = try await SkipRestIntent().perform()
        #expect(box.draft.rest.endsAt == nil)
    }
}

@MainActor
private final class DraftBox {
    var draft: WorkoutDraft
    init(_ draft: WorkoutDraft) { self.draft = draft }
}
