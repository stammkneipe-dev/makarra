import Foundation
import Testing
@testable import Fit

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

private final class Recorder: @unchecked Sendable {
    var authorization: String?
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

    @Test func keepsARejectedTokenOutOfTheKeychain() async {
        let vault = MemoryVault()
        let session = makeSession(vault: vault, status: 401, body: unauthorizedJSON)
        #expect(await session.signIn(pasted: validToken) == .rejected)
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
}
