import Foundation
import HealthKit
import SwiftUI
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "d", count: 43)
private let connectedAt = Date(timeIntervalSince1970: 1_796_000_000)
private let rideID = UUID(uuidString: "6A3F1C2E-0000-4000-8000-000000000001") ?? UUID()

private let rideJSON = #"""
{"id":"r1","client_request_id":"hk-x","performed_on":"2026-11-30","type":"bike","notes":null,"duration_min":62,"distance_km":28.4,"kcal":640,
 "created_at":"2026-11-30T18:00:00.000Z","updated_at":"2026-11-30T18:00:00.000Z"}
"""#

private let weighInJSON = #"{"id":"bw1","measured_on":"2026-11-30","weight_kg":78.4,"notes":null,"created_at":"2026-11-30T07:00:00.000Z"}"#
private let takenJSON = #"{"error":{"code":"conflict","message":"A weigh-in exists for this date.","details":{"id":"bw0","reason":"date_taken"}}}"#

private final class FakeHealth: HealthStore, @unchecked Sendable {
    var rideBatches: [[HealthRide]] = []
    var swimBatches: [[HealthSwim]] = []
    var weightBatches: [[HealthWeight]] = []
    var anchorsSeen: [Data?] = []
    var strength: [(Date, Date)] = []
    var syncIdentifiers: [String] = []
    var weights: [Double] = []
    var asked: [HealthScope] = []
    var status: HealthWriteStatus = .notAsked
    private var served = 0

    var isAvailable: Bool { true }
    func requestAccess(_ scope: HealthScope) async -> Bool {
        asked.append(scope)
        return true
    }

    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { status }

    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> {
        anchorsSeen.append(anchor)
        served += 1
        return HealthBatch(items: rideBatches.isEmpty ? [] : rideBatches.removeFirst(), anchor: Data("a\(served)".utf8))
    }

    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> {
        anchorsSeen.append(anchor)
        served += 1
        return HealthBatch(items: swimBatches.isEmpty ? [] : swimBatches.removeFirst(), anchor: Data("a\(served)".utf8))
    }

    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> {
        anchorsSeen.append(anchor)
        served += 1
        return HealthBatch(items: weightBatches.isEmpty ? [] : weightBatches.removeFirst(), anchor: Data("a\(served)".utf8))
    }

    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws { strength.append((start, end)); syncIdentifiers.append(syncIdentifier) }
    func saveWeight(kg: Double, at date: Date) async throws { weights.append(kg) }
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// Replies in order and keeps every request body as a JSON object.
private final class BodyTransport: HTTPTransport, @unchecked Sendable {
    var replies: [(Int, String)]
    var bodies: [[String: Any]] = []
    /// "POST /api/bodyweight" per request, in order.
    var calls: [String] = []
    private let lock = NSLock()

    init(_ replies: [(Int, String)]) { self.replies = replies }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let reply = lock.withLock { () -> (Int, String)? in
            calls.append("\(request.httpMethod ?? "") \(request.url?.path ?? "")")
            if let data = request.httpBody, let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
                bodies.append(object)
            }
            return replies.isEmpty ? nil : replies.removeFirst()
        }
        guard let (status, body) = reply, let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }
}

/// Replies per path in order; the Gewicht page loads trend and list in parallel.
private final class PathTransport: HTTPTransport, @unchecked Sendable {
    var routes: [String: [(Int, String)]]
    private let lock = NSLock()

    init(_ routes: [String: [(Int, String)]]) { self.routes = routes }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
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

private final class Clock: @unchecked Sendable {
    var now = connectedAt
}

private func ride(id: UUID = rideID, own: Bool = false) -> HealthRide {
    HealthRide(
        id: id,
        start: connectedAt.addingTimeInterval(-3600 * 20),
        end: connectedAt.addingTimeInterval(-3600 * 20 + 62 * 60 + 20),
        distanceKm: 28.437,
        kcal: 640.4,
        sourceName: "Zwift",
        fromThisApp: own
    )
}

private let swimID = UUID(uuidString: "6A3F1C2E-0000-4000-8000-000000000002") ?? UUID()

private let swimJSON = #"""
{"id":"w1","client_request_id":"hk-y","performed_on":"2026-11-29","type":"swim","notes":null,"duration_min":40,"distance_m":1500,"pool_length_m":25,"kcal":380,
 "created_at":"2026-11-29T18:00:00.000Z","updated_at":"2026-11-29T18:00:00.000Z"}
"""#

private func swim(lap: Double? = 25, location: SwimLocation = .pool, own: Bool = false) -> HealthSwim {
    HealthSwim(
        id: swimID,
        start: connectedAt.addingTimeInterval(-3600 * 20),
        end: connectedAt.addingTimeInterval(-3600 * 20 + 40 * 60 + 10),
        distanceM: 1500.4,
        kcal: 380.2,
        lapLengthM: lap,
        location: location,
        sourceName: "Apple Watch",
        fromThisApp: own
    )
}

private func reading(_ kg: Double, hoursBefore: Double, own: Bool = false) -> HealthWeight {
    HealthWeight(id: UUID(), measuredAt: connectedAt.addingTimeInterval(-3600 * hoursBefore), kg: kg, fromThisApp: own)
}

@MainActor
private func makeSync(_ transport: BodyTransport, _ health: FakeHealth, suite: String) async throws -> (HealthSync, UserDefaults) {
    let defaults = try #require(UserDefaults(suiteName: suite))
    defaults.removePersistentDomain(forName: suite)
    let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
    let sync = HealthSync(app: login, store: health, defaults: defaults, now: { connectedAt })
    _ = await sync.connect(.workouts)
    _ = await sync.connect(.bodyMass)
    return (sync, defaults)
}

@MainActor
struct HealthSyncTests {
    @Test func importsARideOnceEvenWhenHealthReturnsItTwice() async throws {
        let health = FakeHealth()
        health.rideBatches = [[ride()], [ride()]]
        let transport = BodyTransport([(201, rideJSON), (200, rideJSON)])
        let (sync, _) = try await makeSync(transport, health, suite: "health-ride-twice")
        try await sync.importRides()
        try await sync.importRides()
        let ids = transport.bodies.compactMap { $0["client_request_id"] as? String }
        #expect(ids == ["hk-" + rideID.uuidString.lowercased(), "hk-" + rideID.uuidString.lowercased()])
        #expect(health.anchorsSeen == [nil, Data("a1".utf8)])
    }

    @Test func turnsAHealthRideIntoTheContractBody() async throws {
        let health = FakeHealth()
        health.rideBatches = [[ride()]]
        let transport = BodyTransport([(201, rideJSON)])
        let (sync, _) = try await makeSync(transport, health, suite: "health-ride-body")
        try await sync.importRides()
        let body = try #require(transport.bodies.first)
        #expect(body["type"] as? String == "bike")
        #expect(body["duration_min"] as? Int == 62)
        #expect(body["distance_km"] as? Double == 28.44)
        #expect(body["kcal"] as? Int == 640)
        #expect(body["notes"] as? String == "Zwift")
        #expect(body["performed_on"] as? String == "2026-11-29")
    }

    @Test func keepsTheAnchorWhenAPostFails() async throws {
        let health = FakeHealth()
        health.rideBatches = [[ride()], [ride()]]
        let transport = BodyTransport([(500, #"{"error":{"code":"internal","message":"boom"}}"#), (201, rideJSON)])
        let (sync, defaults) = try await makeSync(transport, health, suite: "health-anchor-failed")
        await #expect(throws: APIError.self) { try await sync.importRides() }
        #expect(defaults.data(forKey: HealthScope.workouts.anchorKey) == nil)
        try await sync.importRides()
        #expect(health.anchorsSeen == [nil, nil])
        #expect(defaults.data(forKey: HealthScope.workouts.anchorKey) == Data("a2".utf8))
    }

    @Test func skipsWhatThisAppWroteItself() async throws {
        let health = FakeHealth()
        health.rideBatches = [[ride(own: true)]]
        health.weightBatches = [[reading(78.4, hoursBefore: 2, own: true)]]
        let transport = BodyTransport([])
        let (sync, _) = try await makeSync(transport, health, suite: "health-own")
        #expect(try await sync.importRides() == 0)
        #expect(try await sync.importWeights() == 0)
        #expect(transport.bodies.isEmpty)
    }

    @Test func importsTheLatestReadingOfEachDay() async throws {
        let health = FakeHealth()
        // connectedAt is 2026-11-30 01:53 Berlin: 2 h and 4 h before both fall on the 29th.
        health.weightBatches = [[reading(78.9, hoursBefore: 4), reading(78.42, hoursBefore: 2), reading(79.1, hoursBefore: 30)]]
        let transport = BodyTransport([(201, weighInJSON), (201, weighInJSON)])
        let (sync, _) = try await makeSync(transport, health, suite: "health-per-day")
        #expect(try await sync.importWeights() == 2)
        #expect(transport.bodies.map { $0["measured_on"] as? String } == ["2026-11-28", "2026-11-29"])
        #expect(transport.bodies.map { $0["weight_kg"] as? Double } == [79.1, 78.4])
    }

    @Test func aTakenDayTakesTheHealthValueAndKeepsItsNotes() async throws {
        let health = FakeHealth()
        health.weightBatches = [[reading(78.4, hoursBefore: 2)]]
        let transport = BodyTransport([(409, takenJSON), (200, weighInJSON)])
        let (sync, defaults) = try await makeSync(transport, health, suite: "health-taken")
        #expect(try await sync.importWeights() == 1)
        #expect(transport.calls == ["POST /api/bodyweight", "PATCH /api/bodyweight/bw0"])
        let patch = try #require(transport.bodies.last)
        #expect(patch["weight_kg"] as? Double == 78.4)
        #expect(patch.keys.sorted() == ["weight_kg"])
        #expect(defaults.data(forKey: HealthScope.bodyMass.anchorKey) == Data("a1".utf8))
    }

    @Test func theNewestReadingOfATakenDayWins() async throws {
        let health = FakeHealth()
        // Both on the 29th in Berlin.
        health.weightBatches = [[reading(76.2, hoursBefore: 2), reading(77.0, hoursBefore: 4)]]
        let transport = BodyTransport([(409, takenJSON), (200, weighInJSON)])
        let (sync, _) = try await makeSync(transport, health, suite: "health-taken-newest")
        try await sync.importWeights()
        #expect(transport.bodies.map { $0["weight_kg"] as? Double } == [76.2, 76.2])
    }

    @Test func aDayWhoseNewestReadingThisAppWroteIsLeftAlone() async throws {
        let health = FakeHealth()
        // The scale at 4 h before, then Henry's own weigh-in in the app at 2 h before, both the 29th.
        health.weightBatches = [[reading(76.2, hoursBefore: 4), reading(75.0, hoursBefore: 2, own: true)]]
        let transport = BodyTransport([])
        let (sync, _) = try await makeSync(transport, health, suite: "health-own-newest")
        #expect(try await sync.importWeights() == 0)
        #expect(transport.calls.isEmpty)
    }

    @Test func aFailedOverwriteKeepsTheAnchor() async throws {
        let health = FakeHealth()
        health.weightBatches = [[reading(78.4, hoursBefore: 2)]]
        let transport = BodyTransport([(409, takenJSON), (500, #"{"error":{"code":"internal","message":"boom"}}"#)])
        let (sync, defaults) = try await makeSync(transport, health, suite: "health-taken-failed")
        await #expect(throws: APIError.self) { try await sync.importWeights() }
        #expect(defaults.data(forKey: HealthScope.bodyMass.anchorKey) == nil)
    }

    @Test func theFirstImportAfterTheUpdateReadsTheMonthAgain() async throws {
        let health = FakeHealth()
        let (sync, defaults) = try await makeSync(BodyTransport([]), health, suite: "health-reimport")
        // An anchor the old import left behind, past the readings it counted as done.
        defaults.set(Data("old".utf8), forKey: HealthScope.bodyMass.anchorKey)
        try await sync.importWeights()
        try await sync.importWeights()
        #expect(health.anchorsSeen == [nil, Data("a1".utf8)])
    }

    @Test func theQuietHintNeedsAWeekWithoutReadings() async throws {
        let health = FakeHealth()
        let clock = Clock()
        let suite = "health-quiet"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defaults.removePersistentDomain(forName: suite)
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: BodyTransport([(201, weighInJSON)]), tokens: tokens) }
        let sync = HealthSync(app: login, store: health, defaults: defaults, now: { clock.now })
        #expect(!sync.weightsQuiet)
        _ = await sync.connect(.bodyMass)
        try await sync.importWeights()
        #expect(sync.weightsQuiet)
        health.weightBatches = [[reading(78.4, hoursBefore: 2)]]
        try await sync.importWeights()
        #expect(!sync.weightsQuiet)
        let measured = connectedAt.addingTimeInterval(-2 * 3600)
        clock.now = measured.addingTimeInterval(HealthSync.quietWeights)
        #expect(!sync.weightsQuiet)
        clock.now = measured.addingTimeInterval(HealthSync.quietWeights + 3600)
        #expect(sync.weightsQuiet)
        sync.disconnect(.bodyMass)
        #expect(!sync.weightsQuiet)
    }

    @Test func gewichtShowsTheQuietHintOnlyWithoutReadings() async throws {
        let suite = "health-gewicht-quiet"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defaults.removePersistentDomain(forName: suite)
        let trend = #"{"from":"2026-06-01","to":"2026-12-01","points":[],"latest":null,"delta_kg":null,"window_delta_kg":null,"slope_kg_per_week":null}"#
        let list = #"{"entries":[]}"#
        let health = FakeHealth()
        let transport = PathTransport([
            "/api/bodyweight/trend": Array(repeating: (200, trend), count: 4),
            "/api/bodyweight": [(200, list), (200, list), (201, weighInJSON), (200, list)],
        ])
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        let model = WeightModel(app: login, health: HealthSync(app: login, store: health, defaults: defaults, now: { connectedAt }))
        #expect(!model.healthQuiet)
        await model.connectHealth()
        #expect(model.healthQuiet)
        health.weightBatches = [[reading(78.4, hoursBefore: 2)]]
        await model.refresh()
        #expect(!model.healthQuiet)
        #expect(WeightModel.quietHint == "Aus Apple Health kommen keine Werte. Prüfe in Health → Apps → Makarra, ob Körpergewicht lesen erlaubt ist.")
    }

    @Test func gewichtHidesTheConnectRowRightAfterConnecting() async throws {
        let suite = "health-gewicht-row"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defaults.removePersistentDomain(forName: suite)
        let transport = BodyTransport([(200, #"{"latest":null,"points":[],"window_delta_kg":null,"slope_kg_per_week":null}"#), (200, #"{"entries":[]}"#)])
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        let model = WeightModel(app: login, health: HealthSync(app: login, store: FakeHealth(), defaults: defaults, now: { connectedAt }))
        #expect(!model.healthConnected)
        await model.connectHealth()
        #expect(model.healthConnected)
    }

    @Test func exportsOnlyWhileConnected() async throws {
        let health = FakeHealth()
        let (sync, _) = try await makeSync(BodyTransport([]), health, suite: "health-export")
        await sync.exportStrength(start: connectedAt, end: connectedAt.addingTimeInterval(3600), syncIdentifier: "app-x")
        await sync.exportWeight(kg: 78.4, at: connectedAt)
        sync.disconnect(.workouts)
        sync.disconnect(.bodyMass)
        await sync.exportStrength(start: connectedAt, end: connectedAt.addingTimeInterval(3600), syncIdentifier: "app-x")
        await sync.exportWeight(kg: 78.4, at: connectedAt)
        #expect(health.strength.count == 1)
        #expect(health.weights == [78.4])
        #expect(try await sync.importRides() == 0)
    }
}

@MainActor
struct HealthSwimImportTests {
    @Test func turnsAPoolSwimIntoTheContractBody() async throws {
        let health = FakeHealth()
        health.swimBatches = [[swim()]]
        let transport = BodyTransport([(201, swimJSON)])
        let (sync, defaults) = try await makeSync(transport, health, suite: "health-swim-pool")
        #expect(try await sync.importSwims() == 1)
        let body = try #require(transport.bodies.first)
        #expect(body["type"] as? String == "swim")
        #expect(body["client_request_id"] as? String == "hk-" + swimID.uuidString.lowercased())
        #expect(body["duration_min"] as? Int == 40)
        #expect(body["distance_m"] as? Int == 1500)
        #expect(body["pool_length_m"] as? Int == 25)
        #expect(body["kcal"] as? Int == 380)
        #expect(body["distance_km"] == nil)
        #expect(defaults.data(forKey: HealthScope.swimAnchorKey) == Data("a1".utf8))
        #expect(defaults.data(forKey: HealthScope.workouts.anchorKey) == nil)
    }

    @Test func openWaterHasNoPoolLength() throws {
        guard case .swim(_, _, _, _, _, let pool, _) = try #require(HealthSync.workout(swim(lap: 25, location: .openWater))) else {
            Issue.record("expected a swim")
            return
        }
        #expect(pool == nil)
    }

    @Test(arguments: [(Double?.some(50.2), Int?.some(50)), (nil, nil), (5, nil), (33.3, 33)])
    func keepsALapLengthTheAPIAccepts(lap: Double?, expected: Int?) throws {
        guard case .swim(_, _, _, _, _, let pool, _) = try #require(HealthSync.workout(swim(lap: lap, location: .unknown))) else {
            Issue.record("expected a swim")
            return
        }
        #expect(pool == expected)
    }

    @Test func skipsSwimsThisAppWrote() async throws {
        let health = FakeHealth()
        health.swimBatches = [[swim(own: true)]]
        let transport = BodyTransport([])
        let (sync, _) = try await makeSync(transport, health, suite: "health-swim-own")
        #expect(try await sync.importSwims() == 0)
        #expect(transport.bodies.isEmpty)
    }

    @Test func disconnectForgetsTheSwimAnchor() async throws {
        let health = FakeHealth()
        health.swimBatches = [[swim()]]
        let transport = BodyTransport([(201, swimJSON)])
        let (sync, defaults) = try await makeSync(transport, health, suite: "health-swim-disconnect")
        try await sync.importSwims()
        sync.disconnect(.workouts)
        #expect(defaults.data(forKey: HealthScope.swimAnchorKey) == nil)
    }
}

@Suite("Apple Health access")
struct HealthAccessTests {
    /// iOS reports write access only; the three answers map one to one, and nothing claims read.
    @Test func mapsWhatIOSReportsAboutWriting() {
        #expect(HealthWriteStatus(HKAuthorizationStatus.notDetermined) == .notAsked)
        #expect(HealthWriteStatus(HKAuthorizationStatus.sharingDenied) == .denied)
        #expect(HealthWriteStatus(HKAuthorizationStatus.sharingAuthorized) == .allowed)
    }

    @Test func theLineAlwaysSaysWriting() {
        #expect(HealthWriteCopy.line(.allowed) == "Schreiben: Erlaubt")
        #expect(HealthWriteCopy.line(.denied) == "Schreiben: Nicht erlaubt")
        #expect(HealthWriteCopy.line(.notAsked) == "Schreiben: Noch nicht gefragt")
    }

    /// Asking again asks both scopes and marks neither connected: the sheet may not even show.
    @MainActor
    @Test func askingAgainAsksBothScopesAndConnectsNothing() async throws {
        let health = FakeHealth()
        let suite = "health-ask-again"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defaults.removePersistentDomain(forName: suite)
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: BodyTransport([]), tokens: tokens) }
        let sync = HealthSync(app: login, store: health, defaults: defaults, now: { connectedAt })
        await sync.requestAccessAgain()
        #expect(health.asked == [.workouts, .bodyMass])
        #expect(defaults.object(forKey: HealthScope.workouts.connectedKey) == nil)
        #expect(defaults.object(forKey: HealthScope.bodyMass.connectedKey) == nil)
    }

    @MainActor
    @Test func theStatusComesFromTheStore() throws {
        let health = FakeHealth()
        health.status = .denied
        let suite = "health-status"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defaults.removePersistentDomain(forName: suite)
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: BodyTransport([]), tokens: tokens) }
        let sync = HealthSync(app: login, store: health, defaults: defaults, now: { connectedAt })
        #expect(sync.writeStatus(.workouts) == .denied)
    }
}

@Suite("Health permission copy")
struct HealthPermissionCopyTests {
    @Test func explainsTheTypesTheSheetWillAskFor() {
        #expect(HealthPermissionCopy.workouts == "Makarra liest Radfahrten und Schwimmen aus Apple Health, inklusive Schwimmdistanz, und speichert beendete Krafttrainings dort.")
        #expect(HealthPermissionCopy.bodyMass == "Makarra liest dein Körpergewicht aus Apple Health, zum Beispiel von der Waage, und speichert Wiegungen aus der App dort.")
    }

    @Test func continueButtonStaysNeutral() {
        #expect(String(localized: HealthConnectRow.continueButton) == "Weiter")
    }
}
