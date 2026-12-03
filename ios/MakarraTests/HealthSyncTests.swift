import Foundation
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
    var weightBatches: [[HealthWeight]] = []
    var anchorsSeen: [Data?] = []
    var strength: [(Date, Date)] = []
    var syncIdentifiers: [String] = []
    var weights: [Double] = []
    private var served = 0

    var isAvailable: Bool { true }
    func requestAccess(_ scope: HealthScope) async -> Bool { true }

    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> {
        anchorsSeen.append(anchor)
        served += 1
        return HealthBatch(items: rideBatches.isEmpty ? [] : rideBatches.removeFirst(), anchor: Data("a\(served)".utf8))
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
    private let lock = NSLock()

    init(_ replies: [(Int, String)]) { self.replies = replies }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let reply = lock.withLock { () -> (Int, String)? in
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

    @Test func aTakenDayCountsAsDone() async throws {
        let health = FakeHealth()
        health.weightBatches = [[reading(78.4, hoursBefore: 2)]]
        let transport = BodyTransport([(409, takenJSON)])
        let (sync, defaults) = try await makeSync(transport, health, suite: "health-taken")
        #expect(try await sync.importWeights() == 1)
        #expect(defaults.data(forKey: HealthScope.bodyMass.anchorKey) == Data("a1".utf8))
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
