import Foundation
import Testing
@testable import Makarra

private let lastDay = CalendarDate(year: 2026, month: 12, day: 1)

private func progress(last: (Double, Int), first: (Double, Int)?, on day: CalendarDate? = lastDay) throws -> ExerciseProgress {
    ExerciseProgress(
        exerciseID: "bench", exerciseName: "Bench", exerciseNameDE: nil, muscleGroup: "chest",
        lastPerformedOn: try #require(day),
        lastBest: LiftSummary(weightKg: last.0, reps: last.1),
        firstBestInWindow: first.map { LiftSummary(weightKg: $0.0, reps: $0.1) },
        sessionsInWindow: first == nil ? 1 : 2,
        suggestion: .noHistory(sets: 3, reps: 8)
    )
}

struct ProgressionListTests {
    @Test func trendsUpOnMoreWeightOrMoreRepsAtTheSameWeight() throws {
        #expect(KraftStats.trend(try progress(last: (62.5, 6), first: (60, 10))) == .up)
        #expect(KraftStats.trend(try progress(last: (60, 9), first: (60, 8))) == .up)
        #expect(KraftStats.trend(try progress(last: (60, 8), first: (60, 8))) == .flat)
        #expect(KraftStats.trend(try progress(last: (60, 7), first: (60, 8))) == .flat)
        #expect(KraftStats.trend(try progress(last: (57.5, 12), first: (60, 8))) == .down)
        #expect(KraftStats.trend(try progress(last: (60, 8), first: nil)) == .flat)
    }

    @Test func writesTheLastLiftInGerman() throws {
        let german = Locale(identifier: "de_DE")
        #expect(KraftStats.lastLift(try progress(last: (62.5, 8), first: nil), locale: german) == "zuletzt 62,5 kg × 8")
        #expect(KraftStats.lastLift(try progress(last: (100, 5), first: nil), locale: german) == "zuletzt 100 kg × 5")
        #expect(KraftStats.lastLift(try progress(last: (0, 10), first: nil), locale: german) == "zuletzt 10 WH")
    }

    @Test func showsSixRowsUntilAllAreWanted() throws {
        let rows = try (0..<8).map { _ in try progress(last: (60, 8), first: nil) }
        #expect(KraftStats.visibleProgress(rows, showAll: false).count == 6)
        #expect(KraftStats.visibleProgress(rows, showAll: true).count == 8)
        #expect(KraftStats.visibleProgress(Array(rows.prefix(3)), showAll: false).count == 3)
    }
}

/// Answers each path with its fixture and records the queries.
private final class RoutingTransport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var recorded: [URL] = []
    private let bodies: [String: String]

    init(_ bodies: [String: String]) { self.bodies = bodies }

    var urls: [URL] { lock.withLock { recorded } }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        guard let url = request.url, let body = bodies[url.path],
              let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)
        else { throw URLError(.badURL) }
        lock.withLock { recorded.append(url) }
        return (Data(body.utf8), response)
    }
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = "ft_" + String(repeating: "p", count: 43)
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

@MainActor
struct KraftStatsModelTests {
    @Test func loadsWeeksBothKindsOfSessionsAndTheOverview() async throws {
        let transport = RoutingTransport([
            "/api/stats/weeks": Fixture.weeks,
            "/api/sessions": Fixture.sessionList,
            "/api/stats/progression": Fixture.progressionOverview,
        ])
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        // 2026-11-29 12:00 UTC, a Sunday in Berlin: the fixture sessions fall on Saturday and Sunday.
        let model = KraftStatsModel(app: login, now: { Date(timeIntervalSince1970: 1_795_953_600) })
        await model.load()
        #expect(model.weeks?.target == 3)
        #expect(model.progress.map(\.id) == ["barbell-bench-press-medium-grip", "pullups"])
        #expect(model.weekDays.map(\.strength) == [false, false, false, false, false, true, false])
        #expect(model.weekDays.map(\.bike) == [false, false, false, false, false, false, true])
        let sessions = try #require(transport.urls.first { $0.path == "/api/sessions" })
        #expect(sessions.query?.contains("type=") == false)
        let overview = try #require(transport.urls.first { $0.path == "/api/stats/progression" })
        #expect(overview.query == "weeks=8")
    }

    @Test func currentWeekRejectsAnOlderCachedRow() throws {
        let response = try MakarraJSON.decode(WeeksResponse.self, from: Data(Fixture.weeks.utf8))
        let currentToday = try #require(CalendarDate("2026-12-02"))
        #expect(KraftStatsModel.currentWeek(in: response.weeks, today: currentToday)?.weekStart.description == "2026-11-30")
        let nextMonday = try #require(CalendarDate("2026-12-07"))
        #expect(KraftStatsModel.currentWeek(in: response.weeks, today: nextMonday) == nil)
    }
}
