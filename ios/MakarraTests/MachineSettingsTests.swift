import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "a", count: 43)

/// Answers by method and path, and records every request with its body.
private final class SettingsTransport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var recorded: [URLRequest] = []
    private let routes: [String: (Int, String)]

    init(_ routes: [String: (Int, String)]) { self.routes = routes }

    var requests: [URLRequest] { lock.withLock { recorded } }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let key = (request.httpMethod ?? "GET") + " " + (request.url?.path ?? "")
        let reply = lock.withLock { () -> (Int, String)? in
            recorded.append(request)
            return routes[key]
        }
        guard let (status, body) = reply, let url = request.url,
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

@MainActor
private func app(_ transport: SettingsTransport) -> LoginState {
    LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
}

private let path = "/api/exercises/leg-press/settings"

private let seatJSON = #"{"exercise_id":"leg-press","settings":[{"label":"Sitz","value":"4"},{"label":"Polster","value":"2"}],"updated_at":"2026-12-04T08:00:00.000Z"}"#

private let seat = [MachineSetting(label: "Sitz", value: "4"), MachineSetting(label: "Polster", value: "2")]

@MainActor
struct MachineSettingsStoreTests {
    @Test func loadsOnceAndKeepsTheOrder() async {
        let transport = SettingsTransport(["GET " + path: (200, seatJSON)])
        let login = app(transport)
        await login.machineSettings.load(exerciseID: "leg-press", using: login)
        await login.machineSettings.load(exerciseID: "leg-press", using: login)
        #expect(transport.requests.count == 1)
        #expect(login.machineSettings.settings(for: "leg-press") == seat)
    }

    @Test func aWorkerWithoutTheRouteLeavesTheListEmpty() async {
        let missing = #"{"error":{"code":"not_found","message":"Not found."}}"#
        let login = app(SettingsTransport(["GET " + path: (404, missing)]))
        await login.machineSettings.load(exerciseID: "leg-press", using: login)
        #expect(login.machineSettings.settings(for: "leg-press").isEmpty)
    }

    @Test func saveSendsTheWholeListAndReplacesIt() async throws {
        let transport = SettingsTransport(["PUT " + path: (200, seatJSON)])
        let login = app(transport)
        try await login.machineSettings.save(seat, exerciseID: "leg-press", using: login)
        let request = try #require(transport.requests.first)
        #expect(request.httpMethod == "PUT")
        let body = try #require(request.httpBody.flatMap { String(data: $0, encoding: .utf8) })
        #expect(body == #"{"settings":[{"label":"Sitz","value":"4"},{"label":"Polster","value":"2"}]}"#)
        #expect(login.machineSettings.settings(for: "leg-press") == seat)
    }

    @Test func aRefusedSaveKeepsTheOldListAndSignOutEmptiesIt() async {
        let invalid = #"{"error":{"code":"validation","message":"Invalid settings.","details":{"issues":[]}}}"#
        let login = app(SettingsTransport(["GET " + path: (200, seatJSON), "PUT " + path: (400, invalid)]))
        await login.machineSettings.load(exerciseID: "leg-press", using: login)
        await #expect(throws: APIError.self) {
            try await login.machineSettings.save([], exerciseID: "leg-press", using: login)
        }
        #expect(login.machineSettings.settings(for: "leg-press") == seat)
        login.signOut()
        #expect(login.machineSettings.settings(for: "leg-press").isEmpty)
    }
}

struct MachineSettingsTextTests {
    @Test func joinsTheSettingsWithAMiddleDot() {
        #expect(MachineSettingsText.line(seat) == "Sitz 4 · Polster 2")
        #expect(MachineSettingsText.line([MachineSetting(label: "Griff", value: "eng")]) == "Griff eng")
        #expect(MachineSettingsText.line([]) == nil)
    }

    @Test func voiceOverHearsAList() {
        #expect(MachineSettingsText.spoken(seat) == "Einstellungen: Sitz 4, Polster 2")
    }

    @Test func decodesTheContract() throws {
        let decoded = try MakarraJSON.decode(MachineSettings.self, from: Data(seatJSON.utf8))
        #expect(decoded == MachineSettings(exerciseID: "leg-press", settings: seat))
    }
}

struct MachineSettingsDraftTests {
    @Test func takesAtMostFiveRows() {
        var draft = MachineSettingsDraft([])
        for _ in 0..<5 { #expect(draft.add() != nil) }
        #expect(!draft.canAdd)
        #expect(draft.add() == nil)
        #expect(draft.rows.count == 5)
        #expect(draft.suggestions.isEmpty)
    }

    @Test func clampsTextTo24Characters() throws {
        var draft = MachineSettingsDraft([])
        let idAdded = draft.add()
        let id = try #require(idAdded)
        draft.setLabel(String(repeating: "a", count: 30), id: id)
        draft.setValue(String(repeating: "1", count: 25), id: id)
        #expect(draft.rows.first?.label.count == 24)
        #expect(draft.rows.first?.value.count == 24)
    }

    @Test func sendsTrimmedFilledRowsAndSkipsEmptyOnes() throws {
        var draft = MachineSettingsDraft(seat)
        draft.add()
        let idAdded = draft.add(label: "Griff")
        let id = try #require(idAdded)
        draft.setValue(" eng ", id: id)
        #expect(draft.canSave)
        #expect(draft.settings == seat + [MachineSetting(label: "Griff", value: "eng")])
    }

    @Test func refusesHalfRowsAndRepeatedNames() throws {
        var half = MachineSettingsDraft([])
        let idAdded = half.add(label: "Sitz")
        let id = try #require(idAdded)
        #expect(half.problem == .incomplete)
        half.setValue("4", id: id)
        #expect(half.canSave)

        var twice = MachineSettingsDraft(seat)
        let againAdded = twice.add(label: "sitz ")
        let again = try #require(againAdded)
        twice.setValue("5", id: again)
        #expect(twice.problem == .duplicateLabel)
        #expect(!twice.canSave)
    }

    @Test func suggestsOnlyUnusedNames() {
        let draft = MachineSettingsDraft(seat)
        #expect(draft.suggestions == ["Rückenlehne", "Griff", "Fußplatte", "Gewichtsstift"])
    }

    @Test func clearingEveryRowSavesAnEmptyList() {
        var draft = MachineSettingsDraft(seat)
        draft.remove(atOffsets: IndexSet(0..<2))
        #expect(draft.canSave)
        #expect(draft.settings.isEmpty)
    }
}
