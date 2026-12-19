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
        #expect(ReminderPlan.make(week: open, enabled: true, now: now)?.body == "Diese Woche fehlt noch 2 Krafttrainings.")
        let one = WidgetSnapshot.Week(strengthDone: 2, target: 3, rides: 0, weekStart: "2026-11-30")
        #expect(ReminderPlan.make(week: one, enabled: true, now: now)?.body == "Diese Woche fehlt noch ein Krafttraining.")
    }

    @Test func cancelsOnceTheTargetIsMetOrTheSwitchIsOff() {
        #expect(ReminderPlan.make(week: met, enabled: true, now: now) == nil)
        #expect(ReminderPlan.make(week: open, enabled: false, now: now) == nil)
        #expect(ReminderPlan.make(week: nil, enabled: true, now: now) == nil)
    }

    @Test func firesOnSundayAtSix() {
        #expect(ReminderPlan.sundayEvening.weekday == 1)
        #expect(ReminderPlan.sundayEvening.hour == 18)
    }

    @Test func schedulesTheExactSundayEveningOfTheStatsWeek() throws {
        let plan = try #require(ReminderPlan.make(week: open, enabled: true, now: now))
        // Sunday 2026-12-06 18:00 Europe/Berlin.
        #expect(plan.fireDate == Date(timeIntervalSince1970: 1_796_576_400))
        let trigger = ReminderPlan.triggerComponents(for: plan.fireDate)
        #expect(trigger.year == 2026 && trigger.month == 12 && trigger.day == 6)
        #expect(trigger.hour == 18 && trigger.minute == 0)
        #expect(trigger.timeZone?.identifier == "Europe/Berlin")
    }

    @Test func skipsAnExpiredTargetAfterSundayEvening() {
        // Sunday 19:00 Berlin: the 18:00 window passed; must not roll to next Sunday.
        let lateSunday = Date(timeIntervalSince1970: 1_796_580_000)
        #expect(ReminderPlan.make(week: open, enabled: true, now: lateSunday) == nil)
    }

    @Test func skipsLastWeeksStatsOnMonday() {
        // Monday 2026-12-07 00:30 Berlin, still holding the previous week's row.
        let monday = Date(timeIntervalSince1970: 1_796_596_200).addingTimeInterval(3600)
        #expect(ReminderPlan.make(week: open, enabled: true, now: monday) == nil)
    }
}

@MainActor
struct WidgetStaleWeekTests {
    @Test func cachedPreviousWeekBecomesAZeroRingForTheCurrentWeek() throws {
        let response = try MakarraJSON.decode(WeeksResponse.self, from: Data(weeksJSON.utf8))
        // Monday 2026-12-07 09:00 Berlin, the response still holds week 2026-11-30.
        let monday = Date(timeIntervalSince1970: 1_796_626_800)
        let week = try #require(WidgetSync.week(response, now: monday))
        #expect(week.weekStart == "2026-12-07")
        #expect(week.strengthDone == 0)
        #expect(week.target == 3)
        #expect(ReminderPlan.make(week: week, enabled: true, now: monday)?.body == "Diese Woche fehlt noch 3 Krafttrainings.")
    }
}

@MainActor
struct WidgetLateRefreshTests {
    private final class Gate: @unchecked Sendable {
        private let lock = NSLock()
        private var continuations: [CheckedContinuation<Void, Never>] = []
        private var opened = false
        func wait() async {
            await withCheckedContinuation { continuation in
                lock.withLock {
                    if opened { continuation.resume() } else { continuations.append(continuation) }
                }
            }
        }
        func open() {
            lock.withLock {
                opened = true
                let waiting = continuations
                continuations = []
                for continuation in waiting { continuation.resume() }
            }
        }
    }

    private final class OneShotTransport: HTTPTransport, @unchecked Sendable {
        let routes: [String: (Int, String)]
        let gate: Gate
        let gated: Set<String>
        let started: @Sendable (String) -> Void
        init(routes: [String: (Int, String)], gate: Gate = Gate(), gated: Set<String> = [], started: @escaping @Sendable (String) -> Void = { _ in }) {
            self.routes = routes
            self.gate = gate
            self.gated = gated
            self.started = started
        }
        func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
            let path = request.url?.path ?? ""
            started(path)
            if gated.contains(path) { await gate.wait() }
            guard let url = request.url, let (status, body) = routes[path],
                  let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
            else { throw URLError(.cannotConnectToHost) }
            return (Data(body.utf8), response)
        }
    }

    private final class MemoryVault: TokenVault, @unchecked Sendable {
        var stored: String? = validToken
        func token() throws(TokenStoreError) -> String? { stored }
        func save(_ token: String) throws(TokenStoreError) { stored = token }
        func delete() throws(TokenStoreError) { stored = nil }
    }

    @Test func signOutDuringRefreshDropsTheLateResultAndReminder() async {
        let store = temporaryStore()
        let reminder = RecordingReminder()
        let gate = Gate()
        let transport = OneShotTransport(
            routes: ["/api/stats/weeks": (200, weeksJSON), "/api/bodyweight/trend": (200, trendJSON)],
            gate: gate,
            gated: ["/api/stats/weeks", "/api/bodyweight/trend"]
        )
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        let sync = WidgetSync(app: login, store: store, reminder: reminder, reload: {}, now: { now })
        let refresh = Task { await sync.refresh() }
        // Let both requests reach the gate, then sign out before they answer.
        try? await Task.sleep(for: .milliseconds(50))
        await sync.clear()
        gate.open()
        await refresh.value
        #expect(store.load() == nil)
        #expect(reminder.updates.last?.1 == false)
    }

    @Test func partialRefreshByAnotherOwnerDoesNotKeepTheOldField() async throws {
        let store = temporaryStore()
        let oldWeek = WidgetSnapshot.Week(strengthDone: 2, target: 3, rides: 1, weekStart: "2026-11-30")
        store.save(WidgetSnapshot(week: oldWeek, weight: nil, updatedAt: now, owner: "old-owner"))
        let transport = OneShotTransport(routes: ["/api/bodyweight/trend": (200, trendJSON)])
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        let sync = WidgetSync(app: login, store: store, reminder: RecordingReminder(), reload: {}, now: { now })
        await sync.refresh()
        let snapshot = try #require(store.load())
        #expect(snapshot.owner == OfflineCache.scope(for: validToken))
        #expect(snapshot.weight?.kg == 78.4)
        #expect(snapshot.week == nil)
    }
}
