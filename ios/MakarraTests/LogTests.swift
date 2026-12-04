import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "c", count: 43)

private func ride(_ id: String, on day: String, minutes: Int, km: Double? = nil, kcal: Int? = nil) -> String {
    let distance = km.map { String($0) } ?? "null"
    let energy = kcal.map { String($0) } ?? "null"
    return #"{"id":"\#(id)","client_request_id":null,"performed_on":"\#(day)","type":"bike","notes":null,"duration_min":\#(minutes),"distance_km":\#(distance),"kcal":\#(energy),"created_at":"2026-11-01T00:00:00.000Z","updated_at":"2026-11-01T00:00:00.000Z"}"#
}

private func strength(_ id: String, on day: String) -> String {
    #"{"id":"\#(id)","client_request_id":null,"performed_on":"\#(day)","type":"strength","notes":null,"exercises":[],"created_at":"2026-11-01T00:00:00.000Z","updated_at":"2026-11-01T00:00:00.000Z"}"#
}

private func list(_ items: [String]) -> String { #"{"sessions":["# + items.joined(separator: ",") + "]}" }

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// Replies in order and records the query of every request.
private final class PagedTransport: HTTPTransport, @unchecked Sendable {
    var replies: [(Int, String)]
    var queries: [String] = []
    private let lock = NSLock()

    /// Runs before each reply, so a test can look at a model while its request is in flight.
    var inFlight: @Sendable () async -> Void = {}

    init(_ replies: [(Int, String)]) { self.replies = replies }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        await inFlight()
        let reply = lock.withLock { () -> (Int, String)? in
            queries.append(request.url?.query ?? "")
            return replies.isEmpty ? nil : replies.removeFirst()
        }
        guard let (status, body) = reply, let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }
}

@MainActor
private func login(_ transport: PagedTransport) -> LoginState {
    LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
}

struct LogFormatTests {
    @Test func describesARideWithOnlyTheFieldsItHas() throws {
        let full = try MakarraJSON.decode(Workout.self, from: Data(ride("r", on: "2026-12-01", minutes: 62, km: 28.4, kcal: 640).utf8))
        let bare = try MakarraJSON.decode(Workout.self, from: Data(ride("r", on: "2026-12-01", minutes: 45).utf8))
        guard case .bike(let a) = full, case .bike(let b) = bare else {
            Issue.record("expected rides")
            return
        }
        let german = Locale(identifier: "de_DE")
        #expect(LogFormat.ride(a, locale: german) == "62 min · 28,4 km · 640 kcal")
        #expect(LogFormat.ride(b, locale: german) == "45 min")
    }

    @Test func countsRideMinutesInsideTheWeekOnly() throws {
        let rides = try [
            ride("a", on: "2026-11-30", minutes: 30),
            ride("b", on: "2026-12-06", minutes: 40),
            ride("c", on: "2026-12-07", minutes: 50),
            ride("d", on: "2026-11-29", minutes: 60),
        ].map { json -> BikeWorkout in
            guard case .bike(let ride) = try MakarraJSON.decode(Workout.self, from: Data(json.utf8)) else { throw URLError(.badServerResponse) }
            return ride
        }
        #expect(LogFormat.rideMinutes(rides, weekStart: try #require(CalendarDate("2026-11-30"))) == 70)
    }

    @Test func findsTheMondayOfTheIsoWeek() throws {
        #expect(try #require(CalendarDate("2026-12-02")).isoWeekStart == CalendarDate("2026-11-30"))
        #expect(try #require(CalendarDate("2026-11-30")).isoWeekStart == CalendarDate("2026-11-30"))
        #expect(try #require(CalendarDate("2027-01-03")).isoWeekStart == CalendarDate("2026-12-28"))
    }

    @Test func weightChartHugsTheReadings() {
        #expect(WeightChart.domain([80.8, 79.5, 80.4]) == 78...82)
        #expect(WeightChart.domain([80]) == 79...81)
        #expect(WeightChart.domain([]) == 0...1)
    }

    @Test func signsDeltasAndLeavesNilOut() {
        let german = Locale(identifier: "de_DE")
        #expect(LogFormat.signedKg(1.24, locale: german) == "+1,2 kg")
        #expect(LogFormat.signedKg(-0.5, locale: german) == "-0,5 kg")
        #expect(LogFormat.signedKg(nil) == nil)
    }
}

@MainActor
struct WorkoutHistoryTests {
    @Test func mapsTheFilterToTheTypeQuery() async {
        let transport = PagedTransport([(200, list([])), (200, list([])), (200, list([])), (200, list([]))])
        let history = WorkoutHistory(app: login(transport))
        await history.reload()
        await history.reload(scope: .strength)
        await history.reload(scope: .bike)
        await history.reload(scope: .swim)
        #expect(!transport.queries[0].contains("type="))
        // ADR-017: the mixed list asks for swims, which older apps never get.
        #expect(transport.queries[0].contains("include=swim"))
        #expect(transport.queries[1].contains("type=strength"))
        #expect(!transport.queries[1].contains("include="))
        #expect(transport.queries[2].contains("type=bike"))
        #expect(transport.queries[3].contains("type=swim"))
    }

    @Test func pagesWithBeforeAndDropsWorkoutsSeenTwice() async {
        let page1 = (1...WorkoutHistory.pageSize).map { strength("s\($0)", on: "2026-11-\(String(format: "%02d", 30 - $0 / 2))") }
        let transport = PagedTransport([(200, list(page1)), (200, list([strength("s30", on: "2026-11-15"), strength("x", on: "2026-11-14")]))])
        let history = WorkoutHistory(app: login(transport))
        await history.reload()
        #expect(history.workouts.count == WorkoutHistory.pageSize)
        #expect(!history.reachedEnd)
        await history.loadMore()
        #expect(transport.queries[1].contains("before=2026-11-16"))
        #expect(history.workouts.map(\.id).filter { $0 == "s30" }.count == 1)
        #expect(history.workouts.last?.id == "x")
        #expect(history.reachedEnd)
    }
}

struct LoadableTests {
    private let offline = APIError.transport(.notConnectedToInternet)

    @Test func aFirstLoadEndsLoadedEmptyOrFailed() {
        let start = Loadable<[Int]>.loading
        #expect(start.value == nil)
        #expect(start.reloading == .loading)
        #expect(start.finished(.success([1, 2])) == .loaded([1, 2]))
        // Empty is loaded: only now may the empty state show.
        #expect(start.finished(.success([])) == .loaded([]))
        #expect(start.finished(.failure(offline)) == .failed(offline))
    }

    @Test func aRefreshKeepsTheContent() {
        let loaded = Loadable<[Int]>.loaded([1])
        #expect(loaded.reloading == loaded)
        #expect(loaded.finished(.success([1, 2])) == .loaded([1, 2]))
        #expect(loaded.finished(.success([])) == .loaded([]))
        #expect(loaded.finished(.failure(offline)) == loaded)
    }

    @Test func aRetryAfterAFailureShowsThePlaceholderAgain() {
        let failed = Loadable<[Int]>.failed(offline)
        #expect(failed.reloading == .loading)
        #expect(failed.finished(.success([3])) == .loaded([3]))
    }

    @Test func mapChangesOnlyLoadedContent() {
        #expect(Loadable<[Int]>.loaded([1, 2]).map { $0.filter { $0 != 1 } } == .loaded([2]))
        #expect(Loadable<[Int]>.loading.map { $0 + [1] } == .loading)
        #expect(Loadable<[Int]>.failed(offline).map { $0 + [1] } == .failed(offline))
    }
}

@MainActor
struct WorkoutHistoryLoadTests {
    @Test func staysLoadingUntilTheFirstPageThenLoadsEmpty() async {
        let transport = PagedTransport([(200, list([]))])
        let history = WorkoutHistory(app: login(transport), scope: .bike)
        let seen = Observed<Loadable<[Workout]>>()
        transport.inFlight = { await MainActor.run { seen.value = history.content } }
        #expect(history.content == .loading)
        await history.reload()
        #expect(seen.value == .loading)
        #expect(history.content == .loaded([]))
    }

    @Test func aRefreshKeepsTheOldRidesOnScreen() async throws {
        let transport = PagedTransport([(200, list([ride("a", on: "2026-11-30", minutes: 30)])), (200, list([ride("b", on: "2026-12-01", minutes: 40)]))])
        let history = WorkoutHistory(app: login(transport), scope: .bike)
        await history.reload()
        let first = history.content
        #expect(first.value?.map(\.id) == ["a"])
        let seen = Observed<Loadable<[Workout]>>()
        transport.inFlight = { await MainActor.run { seen.value = history.content } }
        await history.reload()
        #expect(seen.value == first)
        #expect(history.content.value?.map(\.id) == ["b"])
    }

    @Test func aFailedFirstLoadIsFailedAndAFailedRefreshKeepsTheList() async {
        let transport = PagedTransport([(500, serverError), (200, list([ride("a", on: "2026-11-30", minutes: 30)])), (500, serverError)])
        let history = WorkoutHistory(app: login(transport), scope: .bike)
        await history.reload()
        guard case .failed = history.content else {
            Issue.record("expected failed, got \(history.content)")
            return
        }
        // The failure is the page's state, not a second alert.
        #expect(history.error == nil)
        await history.reload()
        #expect(history.content.value?.map(\.id) == ["a"])
        await history.reload()
        #expect(history.content.value?.map(\.id) == ["a"])
        #expect(history.error != nil)
    }

    @Test func aNewFilterShowsThePlaceholderInsteadOfTheOldList() async {
        let transport = PagedTransport([(200, list([strength("s", on: "2026-11-30")])), (200, list([]))])
        let history = WorkoutHistory(app: login(transport))
        await history.reload()
        let seen = Observed<Loadable<[Workout]>>()
        transport.inFlight = { await MainActor.run { seen.value = history.content } }
        await history.reload(scope: .bike)
        #expect(seen.value == .loading)
        #expect(history.content == .loaded([]))
    }
}

@MainActor
struct WeightModelLoadTests {
    @Test func staysLoadingUntilTheListArrivesThenLoadsEmpty() async {
        let transport = RouteTransport(["/api/bodyweight/trend": [(200, emptyTrend)], "/api/bodyweight": [(200, #"{"entries":[]}"#)]])
        let model = WeightModel(app: login(transport))
        let seen = Observed<Loadable<WeightLog>>()
        transport.inFlight = { await MainActor.run { seen.value = seen.value ?? model.log } }
        await model.load()
        #expect(seen.value == .loading)
        #expect(model.log.value?.entries == [])
    }

    @Test func aFailedRefreshKeepsTheWeighIns() async {
        let entries = #"{"entries":[{"id":"bw1","measured_on":"2026-12-01","weight_kg":78.4,"notes":null,"created_at":"2026-12-01T07:00:00.000Z"}]}"#
        let transport = RouteTransport(["/api/bodyweight/trend": [(200, emptyTrend), (500, serverError)], "/api/bodyweight": [(200, entries), (500, serverError)]])
        let model = WeightModel(app: login(transport))
        await model.load()
        #expect(model.entries.map(\.id) == ["bw1"])
        await model.load()
        #expect(model.entries.map(\.id) == ["bw1"])
        #expect(model.error != nil)
    }
}

/// Replies per path in order, because the trend and the list load in parallel.
private final class RouteTransport: HTTPTransport, @unchecked Sendable {
    var routes: [String: [(Int, String)]]
    var inFlight: @Sendable () async -> Void = {}
    private let lock = NSLock()

    init(_ routes: [String: [(Int, String)]]) { self.routes = routes }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        await inFlight()
        let path = request.url?.path ?? ""
        let reply = lock.withLock { () -> (Int, String)? in
            guard var queue = routes[path], !queue.isEmpty else { return nil }
            let next = queue.removeFirst()
            routes[path] = queue
            return next
        }
        guard let (status, body) = reply, let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }
}

@MainActor
private func login(_ transport: RouteTransport) -> LoginState {
    LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
}

/// A box a transport hook writes from another task; the tests read it after the await.
private final class Observed<Value>: @unchecked Sendable {
    var value: Value?
}

private let serverError = #"{"error":{"code":"internal","message":"boom"}}"#
private let emptyTrend = #"{"from":"2026-06-01","to":"2026-12-01","points":[],"latest":null,"delta_kg":null,"window_delta_kg":null,"slope_kg_per_week":null}"#

@MainActor
struct WeightModelTests {
    @Test func reportsATakenDayWithTheExistingEntry() async throws {
        let conflict = #"{"error":{"code":"conflict","message":"A weigh-in exists for this date.","details":{"id":"bw1","reason":"date_taken"}}}"#
        let transport = PagedTransport([(409, conflict)])
        let model = WeightModel(app: login(transport))
        let outcome = await model.create(on: try #require(CalendarDate("2026-12-01")), weightKg: 78.4, notes: nil)
        #expect(outcome == .dateTaken(existingID: "bw1"))
    }
}
