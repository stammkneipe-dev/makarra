import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "a", count: 43)
private let profileJSON = #"{"display_name":"henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#
private let unauthorizedJSON = #"{"error":{"code":"unauthorized","message":"A valid bearer token or session is required."}}"#

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String?
    init(_ stored: String? = nil) { self.stored = stored }
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

private struct StubTransport: HTTPTransport {
    let status: Int
    let body: String
    let seen: @Sendable (URLRequest) -> Void

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        seen(request)
        let url = request.url ?? URL(fileURLWithPath: "/")
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}

private final class SwitchableServer: HTTPTransport, @unchecked Sendable {
    var status: Int
    var body: String
    init(status: Int, body: String) {
        self.status = status
        self.body = body
    }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let url = request.url ?? URL(fileURLWithPath: "/")
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}

private final class Recorder: @unchecked Sendable {
    var authorization: String?
}

private struct StubAuthenticator: WebAuthenticator {
    func authenticate(url: URL, callbackScheme: String) async throws -> URL {
        guard let callback = URL(string: "makarra://auth/finish?code=handoff") else {
            throw URLError(.badURL)
        }
        return callback
    }
}

@MainActor
private func makeSession(vault: MemoryVault, status: Int, body: String, recorder: Recorder = Recorder()) -> LoginState {
    LoginState(vault: vault) { tokens in
        APIClient(transport: StubTransport(status: status, body: body) { request in
            recorder.authorization = request.value(forHTTPHeaderField: "Authorization")
        }, tokens: tokens)
    }
}

@MainActor
struct SessionTests {
    @Test func rejectsTextThatIsNotAToken() async {
        let vault = MemoryVault()
        let session = makeSession(vault: vault, status: 200, body: profileJSON)
        #expect(await session.signIn(pasted: "hello") == .notAToken)
        #expect(vault.stored == nil)
        #expect(session.state == .signedOut)
    }

    @Test func storesAVerifiedTokenAndSendsItAsBearer() async {
        let vault = MemoryVault()
        let recorder = Recorder()
        let session = makeSession(vault: vault, status: 200, body: profileJSON, recorder: recorder)
        #expect(await session.signIn(pasted: "  " + validToken + "\n") == nil)
        #expect(vault.stored == validToken)
        #expect(recorder.authorization == "Bearer " + validToken)
        guard case .signedIn(let profile) = session.state else {
            Issue.record("not signed in")
            return
        }
        #expect(profile.displayName == "henry")
    }

    @Test func storesAVerifiedTalosKeyAndSendsItAsBearer() async {
        let key = "stk_v1_" + String(repeating: "t", count: 32)
        let vault = MemoryVault()
        let recorder = Recorder()
        let session = makeSession(vault: vault, status: 200, body: profileJSON, recorder: recorder)
        #expect(await session.signIn(pasted: key) == nil)
        #expect(vault.stored == key)
        #expect(recorder.authorization == "Bearer " + key)
    }

    @Test func keepsARejectedTokenOutOfTheKeychain() async {
        let vault = MemoryVault()
        let session = makeSession(vault: vault, status: 401, body: unauthorizedJSON)
        #expect(await session.signIn(pasted: validToken) == .rejected)
        #expect(vault.stored == nil)
    }

    @Test func startsRestoringWithAStoredTokenSoTheLoginNeverFlashes() async {
        let session = makeSession(vault: MemoryVault(validToken), status: 200, body: profileJSON)
        #expect(session.state == .restoring)
        await session.restore()
        guard case .signedIn = session.state else {
            Issue.record("not signed in after restore")
            return
        }
    }

    @Test func startsSignedOutWithoutAStoredToken() async {
        let session = makeSession(vault: MemoryVault(), status: 200, body: profileJSON)
        #expect(session.state == .signedOut)
        await session.restore()
        #expect(session.state == .signedOut)
    }

    @Test func browserExchangeClientOutdatedOpensTheUpdateScreen() async {
        let body = #"{"error":{"code":"client_outdated","message":"Update.","details":{"store_url":"https://apps.example/ios"}}}"#
        let session = makeSession(vault: MemoryVault(), status: 426, body: body)
        _ = await session.signInWithBrowser(using: StubAuthenticator(), deviceName: "test")
        #expect(session.updateRequired?.storeURL == URL(string: "https://apps.example/ios"))
    }

    @Test func clientOutdatedBlocksButKeepsTheTokenAndTheOutbox() async {
        let vault = MemoryVault(validToken)
        let session = makeSession(
            vault: vault,
            status: 426,
            body: #"{"error":{"code":"client_outdated","message":"Update.","details":{"platform":"ios","minimum":"1.2","store_url":"https://apps.example/ios"}}}"#
        )
        await session.restore()
        #expect(vault.stored == validToken)
        #expect(session.state != .signedOut)
        #expect(session.updateRequired?.storeURL == URL(string: "https://apps.example/ios"))
    }

    @Test func opensOfflineAndKeepsTheTokenWhenTheServerIsUnreachable() async {
        let vault = MemoryVault(validToken)
        let session = makeSession(vault: vault, status: 503, body: #"{"error":{"code":"internal","message":"down"}}"#)
        await session.restore()
        #expect(session.state == .offline)
        #expect(vault.stored == validToken)
    }

    @Test func signsInOnceTheServerIsReachableAgain() async {
        let vault = MemoryVault(validToken)
        let server = SwitchableServer(status: 503, body: #"{"error":{"code":"internal","message":"down"}}"#)
        let session = LoginState(vault: vault) { tokens in APIClient(transport: server, tokens: tokens) }
        await session.restore()
        #expect(session.state == .offline)
        server.status = 200
        server.body = profileJSON
        await session.reconnect()
        guard case .signedIn = session.state else {
            Issue.record("not signed in after reconnect")
            return
        }
    }

    @Test func reconnectWithARevokedTokenSignsOut() async {
        let vault = MemoryVault(validToken)
        let server = SwitchableServer(status: 503, body: #"{"error":{"code":"internal","message":"down"}}"#)
        let session = LoginState(vault: vault) { tokens in APIClient(transport: server, tokens: tokens) }
        await session.restore()
        server.status = 401
        server.body = unauthorizedJSON
        await session.reconnect()
        #expect(session.state == .signedOut)
        #expect(vault.stored == nil)
    }

    @Test func dropsAStoredTokenThatTheServerRevoked() async {
        let vault = MemoryVault(validToken)
        let session = makeSession(vault: vault, status: 401, body: unauthorizedJSON)
        await session.restore()
        #expect(vault.stored == nil)
        #expect(session.state == .signedOut)
    }

    @Test func signsOutOnAnyUnauthorizedError() async {
        let vault = MemoryVault()
        let session = makeSession(vault: vault, status: 200, body: profileJSON)
        _ = await session.signIn(pasted: validToken)
        session.handle(.unauthorized(message: "revoked"))
        #expect(vault.stored == nil)
        #expect(session.state == .signedOut)
    }

    @Test func keepsTheAccountWhenTheDeleteEmailIsWrong() async {
        let vault = MemoryVault()
        let ok = makeSession(vault: vault, status: 200, body: profileJSON)
        _ = await ok.signIn(pasted: validToken)
        let refusing = makeSession(vault: vault, status: 400, body: #"{"error":{"code":"validation","message":"The email does not match this account.","details":{"issues":[{"path":"email","message":"Does not match."}]}}}"#)
        do {
            try await refusing.deleteAccount(email: "wrong@example.com")
            Issue.record("delete should fail")
        } catch {
            guard case .validation = error else {
                Issue.record("expected validation, got \(error)")
                return
            }
        }
        #expect(vault.stored == validToken)
    }

    @Test func forgetsTheTokenAfterTheAccountIsDeleted() async {
        let vault = MemoryVault(validToken)
        let session = makeSession(vault: vault, status: 200, body: #"{"deleted":true,"id":"u1"}"#)
        try? await session.deleteAccount(email: "henry@example.com")
        #expect(vault.stored == nil)
        #expect(session.state == .signedOut)
    }
}
