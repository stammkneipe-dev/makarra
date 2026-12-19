import Foundation
import Testing
@testable import Makarra

/// Answers every request with one canned response and remembers the request.
private final class StubTransport: HTTPTransport, @unchecked Sendable {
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
            let url = request.url ?? URL(filePath: "/")
            guard let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"]) else {
                throw URLError(.badServerResponse)
            }
            return (body.utf8Data, response)
        }
    }
}

private struct FixedToken: TokenSource {
    let value: String?

    func token() throws(TokenStoreError) -> String? { value }
}

private struct BrokenKeychain: TokenSource {
    func token() throws(TokenStoreError) -> String? { throw .keychain(-25308) }
}

@Suite("APIClient")
struct APIClientTests {
    private let token = "ft_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"

    private func client(_ reply: StubTransport.Reply, token: String? = "ft_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", server: APIServer = .production) -> (APIClient, StubTransport) {
        let transport = StubTransport(reply)
        return (APIClient(server: server, transport: transport, tokens: FixedToken(value: token)), transport)
    }

    @Test func dashboardPageIsNotTheLandingPage() {
        #expect(APIServer.production.pageURL(.dashboard)?.absoluteString == "https://makarra.stammkneipe.dev/dashboard")
        #expect(APIServer.production.pageURL(.apiTokens)?.absoluteString == "https://makarra.stammkneipe.dev/dashboard#api-tokens")
        #expect(APIServer.production.pageURL(.mcpSetup)?.absoluteString == "https://makarra.stammkneipe.dev/mcp-setup")
    }

    private func thrown<R>(_ client: APIClient, _ endpoint: Endpoint<R>) async -> APIError? {
        do {
            _ = try await client.send(endpoint)
            return nil
        } catch {
            return error
        }
    }

    private func thrownData<R>(_ client: APIClient, _ endpoint: Endpoint<R>) async -> APIError? {
        do {
            _ = try await client.sendData(endpoint)
            return nil
        } catch {
            return error
        }
    }

    @Test func exportRequestsTheApiDocument() throws {
        let (api, _) = client(.http(status: 200, body: "{}"))
        let request = try api.makeRequest(Endpoint<AccountExport>.export)
        #expect(request.url?.absoluteString == "https://makarra.stammkneipe.dev/api/export")
        #expect(request.httpMethod == "GET")
        #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer \(token)")
    }

    /// The export can be a few MB, so it comes back as the server's bytes, not a decoded model.
    @Test func exportBodyComesBackAsSent() async throws {
        let body = #"{"user":{"id":"u1","email":"a@example.com"},"sessions":[]}"#
        let (api, _) = client(.http(status: 200, body: body))
        #expect(try await api.sendData(Endpoint<AccountExport>.export) == Data(body.utf8))
    }

    @Test func dataRequestMapsErrorsLikeSend() async {
        let (unauthorized, _) = client(.http(status: 401, body: Fixture.errorUnauthorized))
        #expect(await thrownData(unauthorized, Endpoint<AccountExport>.export) == .unauthorized(message: "A valid bearer token or session is required."))
        let (limited, _) = client(.http(status: 429, body: #"{"error":{"code":"rate_limited","message":"Slow down."}}"#))
        #expect(await thrownData(limited, Endpoint<AccountExport>.export) == .rateLimited)
        let (offline, _) = client(.failure(.notConnectedToInternet))
        #expect(await thrownData(offline, Endpoint<AccountExport>.export) == .transport(.notConnectedToInternet))
    }

    @Test func productionBaseURLAndBearerHeader() async throws {
        let (api, transport) = client(.http(status: 200, body: Fixture.sessionList))
        let list = try await api.send(.sessions(limit: 20, type: .bike, before: CalendarDate("2026-11-30")))
        #expect(list.sessions.count == 2)
        let request = try #require(transport.requests.first)
        #expect(request.url?.absoluteString == "https://makarra.stammkneipe.dev/api/sessions?limit=20&type=bike&before=2026-11-30")
        #expect(request.httpMethod == "GET")
        #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer \(token)")
        // The test scheme runs in German (#52); exercise names come back in that language.
        #expect(request.value(forHTTPHeaderField: "Accept-Language") == "de")
    }

    @Test func loopbackServerInDebug() throws {
        let (api, _) = client(.http(status: 200, body: Fixture.health), server: .loopback)
        let request = try api.makeRequest(Endpoint<Health>.health)
        #expect(request.url?.absoluteString == "http://127.0.0.1:8787/api/health")
    }

    @Test func idsAreOneEncodedPathSegment() throws {
        let (api, _) = client(.http(status: 200, body: Fixture.deleted))
        let request = try api.makeRequest(Endpoint<Deleted>.deleteSession(id: "../tokens/x?y"))
        #expect(request.url?.absoluteString == "https://makarra.stammkneipe.dev/api/sessions/..%2Ftokens%2Fx%3Fy")
        #expect(request.httpMethod == "DELETE")
    }

    @Test func sendsTheClientVersionHeader() throws {
        let api = APIClient(
            transport: StubTransport(.http(status: 200, body: Fixture.health)),
            tokens: FixedToken(value: nil),
            clientVersion: ClientVersion(platform: "ios", version: "1.1", build: "7")
        )
        let request = try api.makeRequest(Endpoint<Health>.health)
        #expect(request.value(forHTTPHeaderField: "X-Makarra-Client") == "ios/1.1 (7)")
    }

    @Test func clientOutdatedCarriesTheStoreLink() async {
        let body = #"{"error":{"code":"client_outdated","message":"Update.","details":{"platform":"ios","minimum":"1.2","store_url":"https://apps.example/ios"}}}"#
        let (api, _) = client(.http(status: 426, body: body))
        #expect(
            await thrown(api, .health)
                == .clientOutdated(message: "Update.", storeURL: URL(string: "https://apps.example/ios"))
        )
    }

    @Test func healthNeedsNoToken() async throws {
        let (api, transport) = client(.http(status: 200, body: Fixture.health), token: nil)
        _ = try await api.send(.health)
        #expect(transport.requests.first?.value(forHTTPHeaderField: "Authorization") == nil)
    }

    @Test func missingTokenNeverReachesTheNetwork() async {
        let (api, transport) = client(.http(status: 200, body: Fixture.profile), token: nil)
        #expect(await thrown(api, .profile) == .missingToken)
        #expect(transport.requests.isEmpty)
    }

    @Test func keychainFailureIsTyped() async {
        let api = APIClient(transport: StubTransport(.http(status: 200, body: Fixture.profile)), tokens: BrokenKeychain())
        #expect(await thrown(api, .profile) == .tokenStore(.keychain(-25308)))
    }

    @Test func createSessionSendsTheContractBody() throws {
        let (api, _) = client(.http(status: 201, body: Fixture.bikeSession))
        let date = try #require(CalendarDate("2026-11-29"))
        let endpoint = try Endpoint<Workout>.createSession(.bike(clientRequestID: "c-1", performedOn: date, notes: nil, durationMin: 62, distanceKm: 28.4, kcal: nil))
        let request = try api.makeRequest(endpoint)
        #expect(request.httpMethod == "POST")
        #expect(request.value(forHTTPHeaderField: "Content-Type") == "application/json")
        let body = String(decoding: try #require(request.httpBody), as: UTF8.self)
        #expect(body == #"{"client_request_id":"c-1","distance_km":28.4,"duration_min":62,"kcal":null,"notes":null,"performed_on":"2026-11-29","type":"bike"}"#)
    }

    @Test func replayedCreateDecodesTheExistingSession() async throws {
        let (api, _) = client(.http(status: 200, body: Fixture.strengthSession))
        let date = try #require(CalendarDate("2026-11-28"))
        let session = try await api.send(try .createSession(.strength(clientRequestID: "bot-2026-11-28-1", performedOn: date, notes: nil, exercises: [])))
        #expect(session.id == "6b1f0c2e-1d4b-4b8a-9a51-0d6c7f3e2a11")
    }

    @Test func unauthorizedMapsToItsCase() async {
        let (api, _) = client(.http(status: 401, body: Fixture.errorUnauthorized))
        #expect(await thrown(api, .profile) == .unauthorized(message: "A valid bearer token or session is required."))
    }

    @Test func unauthorizedWithoutOurErrorBodyIsStillUnauthorized() async {
        let (empty, _) = client(.http(status: 401, body: ""))
        #expect(await thrown(empty, .profile) == .unauthorized(message: ""))
        let (html, _) = client(.http(status: 401, body: "<html>Login at proxy</html>"))
        #expect(await thrown(html, .profile) == .unauthorized(message: ""))
        let (htmlData, _) = client(.http(status: 401, body: "<html>Login at proxy</html>"))
        #expect(await thrownData(htmlData, Endpoint<AccountExport>.export) == .unauthorized(message: ""))
    }

    @Test func validationCarriesIssues() async {
        let (api, _) = client(.http(status: 400, body: Fixture.errorValidation))
        #expect(await thrown(api, .weeks()) == .validation(message: "Invalid session.", issues: [.init(path: "duration_min", message: "Not allowed on a strength session.")]))
    }

    @Test func notFoundMapsToItsCase() async {
        let (api, _) = client(.http(status: 404, body: Fixture.errorNotFound))
        #expect(await thrown(api, .session(id: "other-users-id")) == .notFound(message: "No such session.", id: nil))
    }

    @Test func conflictCarriesTheExistingID() async {
        let (api, _) = client(.http(status: 409, body: Fixture.errorConflict))
        #expect(await thrown(api, .trend()) == .conflict(message: "A bodyweight entry for this date exists.", id: "bw-1"))
    }

    @Test func internalMapsToServer() async {
        let (api, _) = client(.http(status: 500, body: Fixture.errorInternal))
        #expect(await thrown(api, .exercises) == .server(message: "Unexpected failure."))
    }

    @Test func nonJSONErrorPageIsUnexpectedStatus() async {
        let (api, _) = client(.http(status: 502, body: "<html>Bad gateway</html>"))
        guard case .unexpectedStatus(502, let payload) = await thrown(api, .profile) else {
            Issue.record("expected unexpectedStatus(502, _)")
            return
        }
        #expect(payload.reason == .notJSON)
    }

    @Test func malformedSuccessBodyIsTyped() async {
        let (api, _) = client(.http(status: 200, body: #"{"sessions":[{"id":"x","type":"strength"}]}"#))
        guard case .malformedResponse(let payload) = await thrown(api, .sessions()) else {
            Issue.record("expected malformedResponse")
            return
        }
        #expect(payload.reason == .missingKey)
        #expect(payload.path.hasPrefix("sessions[0]"))
    }

    @Test func transportFailureIsTyped() async {
        let (api, _) = client(.failure(.notConnectedToInternet))
        #expect(await thrown(api, .profile) == .transport(.notConnectedToInternet))
    }

    @Test func everyErrorCodeHasAnAPIErrorCase() throws {
        for code in ErrorBody.Code.allCases {
            let body = ErrorBody(error: .init(code: code, message: "m", details: nil))
            let mapped = APIError(body)
            switch (code, mapped) {
            case (.unauthorized, .unauthorized), (.forbidden, .forbidden), (.validation, .validation), (.notFound, .notFound),
                 (.conflict, .conflict), (.internal, .server), (.clientOutdated, .clientOutdated):
                break
            default:
                Issue.record("\(code) mapped to \(mapped)")
            }
        }
    }
}
