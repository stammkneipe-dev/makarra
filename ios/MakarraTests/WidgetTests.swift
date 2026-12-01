import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "f", count: 43)
private let now = Date(timeIntervalSince1970: 1_796_000_000)
private let weeksJSON = #"{"target":3,"weeks":[{"week_start":"2026-11-30","week_end":"2026-12-06","strength_sessions":2,"bike_sessions":1,"met_target":false}]}"#
private let trendJSON = #"""
{"from":"2026-06-01","to":"2026-12-01","points":[],"latest":{"id":"bw2","measured_on":"2026-12-01","weight_kg":78.4,"notes":null},
 "delta_kg":-0.3,"window_delta_kg":-1.2,"slope_kg_per_week":-0.05}
"""#

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// Answers by path, so the parallel weeks and trend requests can arrive in any order.
private final class PathTransport: HTTPTransport, @unchecked Sendable {
    let routes: [String: (Int, String)]
    init(_ routes: [String: (Int, String)]) { self.routes = routes }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        guard let url = request.url, let (status, body) = routes[url.path],
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }
}

private final class RecordingReminder: WeeklyReminder, @unchecked Sendable {
    var updates: [(WidgetSnapshot.Week?, Bool)] = []
    func update(for week: WidgetSnapshot.Week?, enabled: Bool) async { updates.append((week, enabled)) }
    func requestPermission() async -> Bool { true }
}

private func temporaryStore() -> WidgetSnapshotStore {
    let directory = FileManager.default.temporaryDirectory.appending(path: "widget-tests-\(UUID().uuidString)")
    try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    return WidgetSnapshotStore(containerURL: directory)
}

struct WidgetSnapshotTests {
    @Test func roundTripsThroughTheAppGroupFile() {
        let store = temporaryStore()
        #expect(store.load() == nil)
        store.save(.sample)
        #expect(store.load() == .sample)
        store.clear()
        #expect(store.load() == nil)
    }

    @Test func aNewWeekStartsAtZeroWhileTheAppIsClosed() {
        let week = WidgetSnapshot.Week(strengthDone: 3, target: 3, rides: 2, weekStart: "2026-11-30")
        // Sunday 2026-12-06 23:30 and Monday 2026-12-07 00:30 in Berlin.
        let sunday = Date(timeIntervalSince1970: 1_796_596_200)
        let monday = sunday.addingTimeInterval(3600)
        #expect(week.current(now: sunday) == week)
        #expect(week.current(now: monday) == .init(strengthDone: 0, target: 3, rides: 0, weekStart: "2026-12-07"))
    }

    @Test func ringFractionCapsAndTreatsAZeroTargetAsMet() {
        #expect(WidgetSnapshot.Week(strengthDone: 2, target: 4, rides: 0, weekStart: "x").fraction == 0.5)
        #expect(WidgetSnapshot.Week(strengthDone: 5, target: 3, rides: 0, weekStart: "x").fraction == 1)
        #expect(WidgetSnapshot.Week(strengthDone: 0, target: 0, rides: 0, weekStart: "x").fraction == 1)
    }
}

@MainActor
struct WidgetSyncTests {
    @Test func writesTheWeekAndTheLatestWeightAndReloads() async throws {
        let store = temporaryStore()
        let reminder = RecordingReminder()
        var reloads = 0
        let transport = PathTransport(["/api/stats/weeks": (200, weeksJSON), "/api/bodyweight/trend": (200, trendJSON)])
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        let sync = WidgetSync(app: login, store: store, reminder: reminder, reload: { reloads += 1 }, now: { now })
        await sync.refresh()
        let snapshot = try #require(store.load())
        #expect(snapshot.week == .init(strengthDone: 2, target: 3, rides: 1, weekStart: "2026-11-30"))
        #expect(snapshot.weight == .init(kg: 78.4, measuredOn: "2026-12-01", deltaKg: -0.3))
        #expect(snapshot.updatedAt == now)
        #expect(reloads == 1)
        #expect(reminder.updates.count == 1)
    }

    @Test func keepsTheOldSnapshotWhenOffline() async {
        let store = temporaryStore()
        store.save(.sample)
        var reloads = 0
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: PathTransport([:]), tokens: tokens) }
        await WidgetSync(app: login, store: store, reminder: RecordingReminder(), reload: { reloads += 1 }).refresh()
        #expect(store.load() == .sample)
        #expect(reloads == 0)
    }

    @Test func signOutClearsTheWidgetsAndTheReminder() async {
        let store = temporaryStore()
        store.save(.sample)
        let reminder = RecordingReminder()
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: PathTransport([:]), tokens: tokens) }
        await WidgetSync(app: login, store: store, reminder: reminder, reload: {}).clear()
        #expect(store.load() == nil)
        #expect(reminder.updates.last?.1 == false)
    }
}

struct ReminderPlanTests {
    private let open = WidgetSnapshot.Week(strengthDone: 1, target: 3, rides: 0, weekStart: "2026-11-30")
    private let met = WidgetSnapshot.Week(strengthDone: 3, target: 3, rides: 0, weekStart: "2026-11-30")

    @Test func remindsWhileTheTargetIsOpen() {
        #expect(ReminderPlan.make(week: open, enabled: true)?.body == "Diese Woche fehlt noch 2 Krafttrainings.")
        let one = WidgetSnapshot.Week(strengthDone: 2, target: 3, rides: 0, weekStart: "2026-11-30")
        #expect(ReminderPlan.make(week: one, enabled: true)?.body == "Diese Woche fehlt noch ein Krafttraining.")
    }

    @Test func cancelsOnceTheTargetIsMetOrTheSwitchIsOff() {
        #expect(ReminderPlan.make(week: met, enabled: true) == nil)
        #expect(ReminderPlan.make(week: open, enabled: false) == nil)
        #expect(ReminderPlan.make(week: nil, enabled: true) == nil)
    }

    @Test func firesOnSundayAtSix() {
        #expect(ReminderPlan.sundayEvening.weekday == 1)
        #expect(ReminderPlan.sundayEvening.hour == 18)
    }
}
