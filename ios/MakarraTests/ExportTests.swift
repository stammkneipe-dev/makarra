import Foundation
import Testing
@testable import Makarra

private let exportToken = "ft_" + String(repeating: "a", count: 43)

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String?
    init(_ stored: String? = nil) { self.stored = stored }
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// One canned reply for every request, and the requests it saw.
private final class ExportTransport: HTTPTransport, @unchecked Sendable {
    enum Reply {
        case http(status: Int, body: String)
        case failure(URLError.Code)
    }

    private let reply: Reply
    private let lock = NSLock()
    private var recorded: [URLRequest] = []

    init(_ reply: Reply) {
        self.reply = reply
    }

    var requests: [URLRequest] {
        lock.withLock { recorded }
    }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        lock.withLock { recorded.append(request) }
        switch reply {
        case .failure(let code):
            throw URLError(code)
        case .http(let status, let body):
            let url = request.url ?? URL(fileURLWithPath: "/")
            let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
            return (Data(body.utf8), response ?? URLResponse())
        }
    }
}

/// Noon UTC on 2026-12-15, which is still 2026-12-15 in Europe/Berlin.
private func exportDay() throws -> Date {
    try #require(ISO8601DateFormatter().date(from: "2026-12-15T12:00:00Z"))
}

@MainActor
@Suite("Settings export")
struct ExportTests {
    @Test func fileNameCarriesTheDay() throws {
        let date = try #require(CalendarDate("2026-12-15"))
        #expect(SharedExport.name(on: date) == "makarra-export-2026-12-15.json")
    }

    @Test func exportFetchesTheApiDocumentAndNamesIt() async throws {
        let body = #"{"user":{"id":"u1","email":"a@example.com"},"sessions":[]}"#
        let transport = ExportTransport(.http(status: 200, body: body))
        let settings = SettingsModel(app: LoginState(vault: MemoryVault(exportToken)) { tokens in
            APIClient(transport: transport, tokens: tokens)
        })
        let now = try exportDay()
        let file = await settings.export(now: now)

        let export = try #require(file)
        #expect(export.data == Data(body.utf8))
        #expect(export.name == "makarra-export-2026-12-15.json")
        let request = try #require(transport.requests.first)
        #expect(request.url?.path() == "/api/export")
        #expect(request.httpMethod == "GET")
    }

    @Test func rateLimitedExportStaysInTheAppAsAMessage() async throws {
        let settings = SettingsModel(app: LoginState(vault: MemoryVault(exportToken)) { tokens in
            APIClient(transport: ExportTransport(.http(status: 429, body: #"{"error":{"code":"rate_limited","message":"Slow down."}}"#)), tokens: tokens)
        })
        let now = try exportDay()
        #expect(await settings.export(now: now) == nil)
        #expect(settings.actionError == .rateLimited)
    }

    @Test func offlineExportKeepsTheTokenAndShowsATransportError() async throws {
        let vault = MemoryVault(exportToken)
        let settings = SettingsModel(app: LoginState(vault: vault) { tokens in
            APIClient(transport: ExportTransport(.failure(.notConnectedToInternet)), tokens: tokens)
        })
        let now = try exportDay()
        #expect(await settings.export(now: now) == nil)
        #expect(settings.actionError == .transport(.notConnectedToInternet))
        #expect(vault.stored == exportToken)
    }

    @Test func unauthorizedExportEndsTheSession() async throws {
        let vault = MemoryVault(exportToken)
        let settings = SettingsModel(app: LoginState(vault: vault) { tokens in
            APIClient(transport: ExportTransport(.http(status: 401, body: #"{"error":{"code":"unauthorized","message":"Revoked."}}"#)), tokens: tokens)
        })
        let now = try exportDay()
        #expect(await settings.export(now: now) == nil)
        #expect(vault.stored == nil)
    }
}
