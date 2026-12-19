import Foundation
import Testing
@testable import Makarra

private let w4Token = "ft_" + String(repeating: "d", count: 43)

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = w4Token
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

@MainActor
private func login(_ transport: any HTTPTransport, cache: any ResponseCache = NoResponseCache()) -> LoginState {
    LoginState(vault: MemoryVault(), cache: cache) { tokens in
        APIClient(transport: transport, tokens: tokens)
    }
}

private func makeTempCache() -> OfflineCache {
    OfflineCache(directory: FileManager.default.temporaryDirectory
        .appending(path: "TrackingHistoryFixTests-\(UUID().uuidString)", directoryHint: .isDirectory))
}

private let errorJSON = #"{"error":{"code":"internal","message":"boom"}}"#
private let notFoundJSON = #"{"error":{"code":"not_found","message":"No such route."}}"#
private let profileJSON = #"{"display_name":"henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#
private let emptyWeightTrendJSON = #"{"from":"2026-06-01","to":"2026-12-01","points":[],"latest":null,"delta_kg":null,"window_delta_kg":null,"slope_kg_per_week":null}"#

private func trendJSON(kind: String, value: Double) -> String {
    let point = #"{"id":"p1","measured_on":"2026-12-01","value_cm":\#(value),"notes":null}"#
    return #"{"kind":"\#(kind)","from":"2026-06-01","to":"2026-12-01","points":[\#(point)],"latest":\#(point),"delta_cm":null,"window_delta_cm":null,"slope_cm_per_week":null}"#
}

private func measurementJSON(id: String, value: Double = 80) -> String {
    #"{"id":"\#(id)","measured_on":"2026-01-02","kind":"waist","value_cm":\#(value),"notes":null,"created_at":"2026-01-02T08:00:00.000Z"}"#
}

private func bodyweightJSON(id: String) -> String {
    #"{"id":"\#(id)","measured_on":"2026-01-02","weight_kg":78.4,"notes":null,"created_at":"2026-01-02T08:00:00.000Z"}"#
}

private func bodyweightListJSON(_ items: [String]) -> String {
    #"{"entries":[\#(items.joined(separator: ","))]}"#
}

private func sessionJSON(id: String, on day: String, type: String = "strength") -> String {
    if type == "run" {
        return #"{"id":"\#(id)","performed_on":"\#(day)","type":"run"}"#
    }
    return #"{"id":"\#(id)","client_request_id":null,"performed_on":"\#(day)","type":"strength","notes":null,"exercises":[],"created_at":"2026-11-01T00:00:00.000Z","updated_at":"2026-11-01T00:00:00.000Z"}"#
}

private func rideJSON(id: String, on day: String) -> String {
    #"{"id":"\#(id)","client_request_id":null,"performed_on":"\#(day)","type":"bike","notes":null,"duration_min":30,"distance_km":null,"kcal":null,"created_at":"2026-11-01T00:00:00.000Z","updated_at":"2026-11-01T00:00:00.000Z"}"#
}

private func sessionListJSON(_ items: [String]) -> String {
    #"{"sessions":[\#(items.joined(separator: ","))]}"#
}

/// Answers by "METHOD /path" with queued replies, and records every request.
private final class QueueTransport: HTTPTransport, @unchecked Sendable {
    var routes: [String: [(Int, String)]]
    private(set) var requests: [URLRequest] = []
    private let lock = NSLock()

    init(_ routes: [String: [(Int, String)]]) {
        self.routes = routes
    }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let key = (request.httpMethod ?? "GET") + " " + (request.url?.path ?? "")
        let reply = lock.withLock { () -> (Int, String)? in
            requests.append(request)
            guard var queue = routes[key], !queue.isEmpty else { return nil }
            let next = queue.removeFirst()
            routes[key] = queue
            return next
        }
        guard let (status, body) = reply, let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }

    var queries: [String] {
        lock.withLock { requests.compactMap { $0.url?.query } }
    }
}

/// Answers by "METHOD /path" from a switchable table; `offline` fails like airplane mode.
private final class ToggleTransport: HTTPTransport, @unchecked Sendable {
    var offline = false
    var routes: [String: (Int, String)]
    private(set) var requests: [URLRequest] = []
    private let lock = NSLock()

    init(_ routes: [String: (Int, String)]) {
        self.routes = routes
    }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        if offline { throw URLError(.notConnectedToInternet) }
        let key = (request.httpMethod ?? "GET") + " " + (request.url?.path ?? "")
        let reply = lock.withLock { () -> (Int, String) in
            requests.append(request)
            return routes[key] ?? (404, notFoundJSON)
        }
        guard let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: reply.0, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(reply.1.utf8), response)
    }
}

// MARK: - #28

/// Waist succeeds at once, chest waits at a gate and then fails, hips succeeds at once.
private final class SelectionTransport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var started = false
    private var startWaiter: CheckedContinuation<Void, Never>?
    private var releaseContinuation: CheckedContinuation<Void, Never>?
    private var released = false

    func waitForChestStart() async {
        await withCheckedContinuation { continuation in
            lock.lock()
            if started {
                lock.unlock()
                continuation.resume()
            } else {
                startWaiter = continuation
                lock.unlock()
            }
        }
    }

    func releaseChest() {
        lock.lock()
        released = true
        let continuation = releaseContinuation
        releaseContinuation = nil
        lock.unlock()
        continuation?.resume()
    }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let url = request.url ?? URL(fileURLWithPath: "/")
        let query = url.query ?? ""
        if query.contains("kind=chest") {
            await withCheckedContinuation { continuation in
                lock.lock()
                started = true
                let waiter = startWaiter
                startWaiter = nil
                if released {
                    lock.unlock()
                    waiter?.resume()
                    continuation.resume()
                } else {
                    releaseContinuation = continuation
                    lock.unlock()
                    waiter?.resume()
                }
            }
            return reply(url: url, status: 500, body: errorJSON)
        }
        if query.contains("kind=waist") {
            return reply(url: url, status: 200, body: trendJSON(kind: "waist", value: 80))
        }
        if query.contains("kind=hips") {
            return reply(url: url, status: 200, body: trendJSON(kind: "hips", value: 90))
        }
        return reply(url: url, status: 200, body: #"{"entries":[]}"#)
    }

    private func reply(url: URL, status: Int, body: String) -> (Data, URLResponse) {
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}

@MainActor
struct MeasurementSelectionTests {
    @Test func clearsTheOldTrendWhenSelectionFails() async {
        let transport = SelectionTransport()
        let model = MeasurementModel(app: login(transport))
        await model.load()
        #expect(model.trend?.kind == "waist")

        let selection = Task { await model.select("chest") }
        await transport.waitForChestStart()
        #expect(model.kind == "chest")
        #expect(model.trend == nil)
        transport.releaseChest()
        await selection.value
        #expect(model.trend == nil)
        #expect(model.error != nil)
    }

    @Test func discardsALateReplyForAnEarlierKind() async {
        let transport = SelectionTransport()
        let model = MeasurementModel(app: login(transport))
        let first = Task { await model.select("chest") }
        await transport.waitForChestStart()
        let second = Task { await model.select("hips") }
        await second.value
        #expect(model.kind == "hips")
        #expect(model.trend?.kind == "hips")
        transport.releaseChest()
        await first.value
        #expect(model.kind == "hips")
        #expect(model.trend?.kind == "hips")
        #expect(model.error == nil)
    }
}

// MARK: - #32

struct BerlinDayTests {
    @Test func berlinDayIsBackendDayEvenWhenDeviceIsLosAngeles() throws {
        let losAngeles = try #require(TimeZone(identifier: "America/Los_Angeles"))
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = losAngeles
        // Monday 20:00 in Los Angeles is already Tuesday morning in Berlin.
        let evening = try #require(calendar.date(from: DateComponents(year: 2026, month: 12, day: 1, hour: 20)))
        #expect(CalendarDate.berlin.identifier == "Europe/Berlin")
        #expect(CalendarDate.today(now: evening)?.description == "2026-12-02")
        #expect(CalendarDate.today(now: evening, timeZone: losAngeles)?.description == "2026-12-01")
    }
}

// MARK: - #38/#44

@MainActor
struct HistoryInvalidationTests {
    @Test func confirmedWritesDropAffectedReadsAndBumpRevisions() async throws {
        let cache = makeTempCache()
        defer { cache.removeAll() }
        let scope = OfflineCache.scope(for: w4Token)
        let transport = ToggleTransport([
            "GET /api/bodyweight": (200, bodyweightListJSON([bodyweightJSON(id: "bw1")])),
            "GET /api/bodyweight/trend": (200, emptyWeightTrendJSON),
            "GET /api/profile": (200, profileJSON),
            "GET /api/sessions": (200, sessionListJSON([])),
            "GET /api/sessions/w1": (200, sessionJSON(id: "w1", on: "2026-11-20")),
            "PATCH /api/sessions/w1": (200, sessionJSON(id: "w1", on: "2026-11-20")),
            "DELETE /api/bodyweight/bw1": (200, #"{"deleted":true,"id":"bw1"}"#),
        ])
        let app = login(transport, cache: cache)
        _ = try await app.send(.bodyweight(limit: 100))
        _ = try await app.send(.trend(weeks: 26))
        _ = try await app.send(.profile)
        _ = try await app.send(.sessions(limit: 30))
        _ = try await app.send(.session(id: "w1"))

        let listKey = LoginState.cacheKey(.bodyweight(limit: 100))
        let trendKey = LoginState.cacheKey(.trend(weeks: 26))
        let profileKey = LoginState.cacheKey(.profile)
        let sessionsKey = LoginState.cacheKey(.sessions(limit: 30))
        let sessionKey = LoginState.cacheKey(.session(id: "w1"))
        #expect(cache.load(for: listKey, scope: scope) != nil)
        #expect(cache.load(for: sessionsKey, scope: scope) != nil)

        _ = try await app.send(.deleteBodyweight(id: "bw1"))
        #expect(app.bodyweightRevision == 1)
        #expect(cache.load(for: listKey, scope: scope) == nil)
        #expect(cache.load(for: trendKey, scope: scope) == nil)
        #expect(cache.load(for: profileKey, scope: scope) == nil)
        #expect(cache.load(for: sessionsKey, scope: scope) != nil)

        _ = try await app.send(try .updateSession(id: "w1", .notes("edited")))
        #expect(app.workoutsRevision == 1)
        #expect(cache.load(for: sessionsKey, scope: scope) == nil)
        #expect(cache.load(for: sessionKey, scope: scope) == nil)

        transport.offline = true
        await #expect(throws: APIError.self) {
            _ = try await app.send(.bodyweight(limit: 100))
        }
    }

    @Test func aFailedWriteLeavesCacheAndRevisionsAlone() async throws {
        let cache = makeTempCache()
        defer { cache.removeAll() }
        let scope = OfflineCache.scope(for: w4Token)
        let transport = ToggleTransport([
            "GET /api/bodyweight": (200, bodyweightListJSON([bodyweightJSON(id: "bw1")])),
            "DELETE /api/bodyweight/bw1": (500, errorJSON),
        ])
        let app = login(transport, cache: cache)
        _ = try await app.send(.bodyweight(limit: 100))
        let key = LoginState.cacheKey(.bodyweight(limit: 100))
        await #expect(throws: APIError.self) {
            _ = try await app.send(.deleteBodyweight(id: "bw1"))
        }
        #expect(app.bodyweightRevision == 0)
        #expect(cache.load(for: key, scope: scope) != nil)
    }

    @Test func cachePrefixRemovalKeepsOtherResources() {
        let cache = makeTempCache()
        defer { cache.removeAll() }
        cache.save(Data("one".utf8), for: "GET api/sessions?limit=30", scope: "a")
        cache.save(Data("two".utf8), for: "GET api/sessions?limit=30&before=2026-11-16", scope: "a")
        cache.save(Data("three".utf8), for: "GET api/bodyweight?limit=100", scope: "a")
        cache.remove(matching: "GET api/sessions", scope: "a")
        #expect(cache.load(for: "GET api/sessions?limit=30", scope: "a") == nil)
        #expect(cache.load(for: "GET api/sessions?limit=30&before=2026-11-16", scope: "a") == nil)
        #expect(cache.load(for: "GET api/bodyweight?limit=100", scope: "a")?.data == Data("three".utf8))
    }

    @Test func aStaleHistoryReloadsOnceAfterAConfirmedWrite() async throws {
        let transport = QueueTransport([
            "GET /api/sessions": [
                (200, sessionListJSON([])),
                (200, sessionListJSON([rideJSON(id: "b1", on: "2026-11-29")])),
            ],
            "POST /api/sessions": [(201, rideJSON(id: "b1", on: "2026-11-29"))],
        ])
        let app = login(transport)
        let history = WorkoutHistory(app: app, scope: .bike)
        await history.reload()
        #expect(history.workouts.isEmpty)
        #expect(!history.isStale)

        let day = try #require(CalendarDate("2026-11-29"))
        let ride: Workout = try await app.send(try .createSession(.bike(
            clientRequestID: "w4-test", performedOn: day, notes: nil, durationMin: 30, distanceKm: nil, kcal: nil
        )))
        #expect(ride.id == "b1")
        #expect(app.workoutsRevision == 1)
        #expect(history.isStale)

        await history.reloadIfStale()
        #expect(history.workouts.map(\.id) == ["b1"])
        #expect(!history.isStale)

        let gets = transport.requests.filter { ($0.httpMethod ?? "") == "GET" }.count
        await history.reloadIfStale()
        #expect(transport.requests.filter { ($0.httpMethod ?? "") == "GET" }.count == gets)
    }
}

// MARK: - #39

@MainActor
struct HistoryPaginationTests {
    @Test func aFullPageWithAnUnknownWorkoutStillHasMore() async {
        let known = (1...29).map { sessionJSON(id: "s\($0)", on: "2026-11-20") }
        let page1 = sessionListJSON(known + [sessionJSON(id: "u1", on: "2026-11-19", type: "run")])
        let transport = QueueTransport([
            "GET /api/sessions": [
                (200, page1),
                (200, sessionListJSON([sessionJSON(id: "old", on: "2026-11-01")])),
            ],
        ])
        let history = WorkoutHistory(app: login(transport))
        await history.reload()
        #expect(history.workouts.count == 29)
        #expect(!history.reachedEnd)

        await history.loadMore()
        #expect(transport.queries[1].contains("before=2026-11-20"))
        #expect(history.workouts.last?.id == "old")
        #expect(history.reachedEnd)
    }

    @Test func aDayFillingThePageSkipsToTheDayBeforeInsteadOfLooping() async throws {
        let sameDay = (1...WorkoutHistory.pageSize).map { sessionJSON(id: "s\($0)", on: "2026-11-20") }
        let transport = QueueTransport([
            "GET /api/sessions": [
                (200, sessionListJSON(sameDay)),
                (200, sessionListJSON(sameDay)),
                (200, sessionListJSON([sessionJSON(id: "old", on: "2026-11-19")])),
            ],
        ])
        let history = WorkoutHistory(app: login(transport))
        await history.reload()
        #expect(history.workouts.count == WorkoutHistory.pageSize)
        #expect(!history.reachedEnd)

        await history.loadMore()
        #expect(transport.queries.count == 3)
        #expect(transport.queries[1].contains("before=2026-11-21"))
        #expect(transport.queries[2].contains("before=2026-11-20"))
        #expect(history.workouts.map(\.id).last == "old")
        #expect(Set(history.workouts.map(\.id)).count == WorkoutHistory.pageSize + 1)
        #expect(history.reachedEnd)
    }
}

// MARK: - #42

struct TrackerInputTests {
    @Test func separatesBlankFromInvalidFields() {
        #expect(TrackerInput.kilometers("") == .empty)
        #expect(TrackerInput.kilometers(" 28,4 ") == .value(28.4))
        #expect(TrackerInput.kilometers("abc") == .invalid)
        #expect(TrackerInput.kilometers("501") == .invalid)

        #expect(TrackerInput.meters("") == .empty)
        #expect(TrackerInput.meters("1 500") == .value(1500))
        #expect(TrackerInput.meters("1\u{00A0}500") == .value(1500))
        #expect(TrackerInput.meters("640 kcal") == .invalid)
        #expect(TrackerInput.meters("1500,5") == .invalid)
        #expect(TrackerInput.meters("100001") == .invalid)

        #expect(TrackerInput.kcal("") == .empty)
        #expect(TrackerInput.kcal("640") == .value(640))
        #expect(TrackerInput.kcal("1 500") == .value(1500))
        #expect(TrackerInput.kcal("640 kcal") == .invalid)
        #expect(TrackerInput.kcal("10001") == .invalid)
    }
}

// MARK: - #43

private func setJSON(reps: Int, weight: Double) -> String {
    #"{"id":"set1","set_number":1,"reps":\#(reps),"weight_kg":\#(weight),"duration_s":null,"distance_m":null,"level":null}"#
}

private func workoutJSON(reps: Int, weight: Double) -> String {
    let entry = #"{"id":"e1","exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":"Kniebeuge","position":1,"notes":null,"sets":[\#(setJSON(reps: reps, weight: weight))]}"#
    return #"{"id":"w1","client_request_id":null,"performed_on":"2026-11-20","type":"strength","notes":"Beine","exercises":[\#(entry)],"created_at":"2026-11-20T18:00:00.000Z","updated_at":"2026-11-20T18:00:00.000Z"}"#
}

/// A tiny stateful /api/sets server: the first PATCH waits at a gate, reloads see committed state.
private final class SetEditTransport: HTTPTransport, @unchecked Sendable {
    private struct SetBody: Decodable {
        let reps: Int?
        let weightKg: Double?

        enum CodingKeys: String, CodingKey {
            case reps
            case weightKg = "weight_kg"
        }
    }

    private let lock = NSLock()
    private var reps = 8
    private var weight = 60.0
    private var writes: [String] = []
    private var patchCount = 0
    private var startWaiters: [CheckedContinuation<Void, Never>] = []
    private var releaseContinuation: CheckedContinuation<Void, Never>?
    private var released = false

    func waitForFirstPatch() async {
        await withCheckedContinuation { continuation in
            lock.lock()
            if patchCount > 0 {
                lock.unlock()
                continuation.resume()
            } else {
                startWaiters.append(continuation)
                lock.unlock()
            }
        }
    }

    func releaseFirstPatch() {
        lock.lock()
        released = true
        let continuation = releaseContinuation
        releaseContinuation = nil
        lock.unlock()
        continuation?.resume()
    }

    var recordedWrites: [String] {
        lock.withLock { writes }
    }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let method = request.httpMethod ?? "GET"
        let path = request.url?.path ?? ""
        let url = request.url ?? URL(fileURLWithPath: "/")
        if method == "PATCH" && path == "/api/sets/set1" {
            let data = request.httpBody ?? Data()
            let bodyText = String(decoding: data, as: UTF8.self)
            let body = try JSONDecoder().decode(SetBody.self, from: data)
            let outcome = lock.withLock { () -> (holdFirst: Bool, current: (Int, Double), waiters: [CheckedContinuation<Void, Never>], alreadyReleased: Bool) in
                patchCount += 1
                if let reps = body.reps { self.reps = reps }
                if let weight = body.weightKg { self.weight = weight }
                writes.append("PATCH \(path) \(bodyText)")
                let waiters = startWaiters
                startWaiters = []
                return (patchCount == 1, (self.reps, self.weight), waiters, released)
            }
            for waiter in outcome.waiters { waiter.resume() }
            if outcome.holdFirst && !outcome.alreadyReleased {
                await withCheckedContinuation { continuation in
                    lock.lock()
                    if released {
                        lock.unlock()
                        continuation.resume()
                    } else {
                        releaseContinuation = continuation
                        lock.unlock()
                    }
                }
            }
            return reply(url: url, status: 200, body: setJSON(reps: outcome.current.0, weight: outcome.current.1))
        }
        if method == "GET" && path == "/api/sessions/w1" {
            let current = lock.withLock { (reps, weight) }
            return reply(url: url, status: 200, body: workoutJSON(reps: current.0, weight: current.1))
        }
        return reply(url: url, status: 404, body: notFoundJSON)
    }

    private func reply(url: URL, status: Int, body: String) -> (Data, URLResponse) {
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}

@MainActor
struct WorkoutEditorSerializationTests {
    @Test func aQueuedRepsEditKeepsTheWeightEditBeforeIt() async throws {
        let transport = SetEditTransport()
        let app = login(transport)
        let initial = try MakarraJSON.decode(Workout.self, from: Data(workoutJSON(reps: 8, weight: 60).utf8))
        let editor = WorkoutEditor(workout: initial, app: app)
        guard case .strength(let session) = editor.workout else {
            Issue.record("expected strength workout")
            return
        }
        let set = try #require(session.exercises.first?.sets.first)

        let first = Task { await editor.setWeight(62.5, of: set) }
        await transport.waitForFirstPatch()
        let second = Task { await editor.setReps(9, of: set) }
        for _ in 0..<5 { await Task.yield() }
        transport.releaseFirstPatch()
        await first.value
        await second.value

        #expect(transport.recordedWrites == [
            #"PATCH /api/sets/set1 {"reps":8,"warmup":false,"weight_kg":62.5}"#,
            #"PATCH /api/sets/set1 {"reps":9,"warmup":false,"weight_kg":62.5}"#,
        ])
        guard case .strength(let updated) = editor.workout else {
            Issue.record("expected strength workout")
            return
        }
        let saved = try #require(updated.exercises.first?.sets.first)
        #expect(saved.reps == 9)
        #expect(saved.weightKg == 62.5)
    }
}

// MARK: - #45

@MainActor
struct DateTakenResolutionTests {
    @Test func fetchesAnOlderWeightByItsConflictID() async {
        let transport = QueueTransport([
            "GET /api/bodyweight/trend": [(200, emptyWeightTrendJSON)],
            "GET /api/bodyweight": [(200, bodyweightListJSON([bodyweightJSON(id: "new")]))],
            "GET /api/bodyweight/old": [(200, bodyweightJSON(id: "old"))],
        ])
        let model = WeightModel(app: login(transport))
        await model.load()
        #expect(model.entry(id: "old") == nil)

        let fetched = await model.resolveEntry(id: "old")
        #expect(fetched?.id == "old")
        let before = transport.requests.count
        let local = await model.resolveEntry(id: "new")
        #expect(local?.id == "new")
        #expect(transport.requests.count == before)
    }

    @Test func fetchesAnOlderMeasurementByItsConflictID() async {
        let transport = QueueTransport([
            "GET /api/measurements": [(200, #"{"entries":[]}"#)],
            "GET /api/measurements/trend": [(200, trendJSON(kind: "waist", value: 80))],
            "GET /api/measurements/old": [(200, measurementJSON(id: "old"))],
        ])
        let model = MeasurementModel(app: login(transport))
        await model.load()
        #expect(model.entry(id: "old") == nil)

        let fetched = await model.resolveEntry(id: "old")
        #expect(fetched?.id == "old")
        #expect(fetched?.valueCm == 80)
    }
}
