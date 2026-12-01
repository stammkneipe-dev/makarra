import Foundation
import Testing
@testable import Makarra

private let issuedToken = "ft_" + String(repeating: "g", count: 43)
private let profileJSON = #"{"display_name":"henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String?
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// Answers the exchange and the profile check, and records what the app sent.
private final class LoginTransport: HTTPTransport, @unchecked Sendable {
    let exchangeStatus: Int
    var requests: [URLRequest] = []
    private let lock = NSLock()

    init(exchangeStatus: Int = 200) { self.exchangeStatus = exchangeStatus }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        lock.withLock { requests.append(request) }
        let url = request.url ?? URL(fileURLWithPath: "/")
        let (status, body) = url.path == "/auth/app/exchange"
            ? (exchangeStatus, exchangeStatus == 200 ? #"{"token":"\#(issuedToken)"}"# : #"{"error":{"code":"unauthorized","message":"x"}}"#)
            : (200, profileJSON)
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}

@MainActor
private struct FakeAuthenticator: WebAuthenticator {
    let callback: Result<URL, Error>
    let seen: (URL) -> Void

    func authenticate(url: URL, callbackScheme: String) async throws -> URL {
        seen(url)
        return try callback.get()
    }
}

@MainActor
private func login(_ transport: LoginTransport, vault: MemoryVault) -> LoginState {
    LoginState(vault: vault) { tokens in APIClient(transport: transport, tokens: tokens) }
}

@MainActor
struct AppLoginTests {
    @Test func startsAccessWithTheIosClient() throws {
        let url = try #require(AppLogin.startURL(server: .production))
        #expect(url.absoluteString == "https://makarra.stammkneipe.dev/auth/oidc/access/start?client=ios")
    }

    @Test func readsTheCodeOnlyFromTheMakarraCallback() throws {
        #expect(AppLogin.handoffCode(from: try #require(URL(string: "makarra://auth/finish?code=abc"))) == "abc")
        #expect(AppLogin.handoffCode(from: try #require(URL(string: "makarra://auth/finish?code="))) == nil)
        #expect(AppLogin.handoffCode(from: try #require(URL(string: "evil://auth/finish?code=abc"))) == nil)
        #expect(AppLogin.handoffCode(from: try #require(URL(string: "makarra://other?code=abc"))) == nil)
    }

    @Test func exchangesTheCodeVerifiesAndStoresTheToken() async throws {
        let transport = LoginTransport()
        let vault = MemoryVault()
        let session = login(transport, vault: vault)
        var opened: URL?
        let authenticator = FakeAuthenticator(callback: .success(try #require(URL(string: "makarra://auth/finish?code=one-time")))) { opened = $0 }

        #expect(await session.signInWithBrowser(using: authenticator, deviceName: "Oscar") == nil)
        #expect(opened?.query == "client=ios")
        #expect(vault.stored == issuedToken)
        guard case .signedIn = session.state else {
            Issue.record("not signed in")
            return
        }
        let exchange = try #require(transport.requests.first)
        #expect(exchange.url?.path == "/auth/app/exchange")
        #expect(exchange.value(forHTTPHeaderField: "Authorization") == nil)
        let body = try #require(exchange.httpBody.flatMap { try JSONSerialization.jsonObject(with: $0) as? [String: String] })
        #expect(body == ["code": "one-time", "device_name": "Oscar"])
        #expect(transport.requests.last?.value(forHTTPHeaderField: "Authorization") == "Bearer " + issuedToken)
    }

    @Test func cancellingTheSheetStoresNothingAndSaysNothing() async {
        let vault = MemoryVault()
        let session = login(LoginTransport(), vault: vault)
        let authenticator = FakeAuthenticator(callback: .failure(URLError(.cancelled))) { _ in }
        let failure = await session.signInWithBrowser(using: authenticator, deviceName: "Oscar")
        #expect(failure == .cancelled)
        #expect(failure?.userMessage == nil)
        #expect(vault.stored == nil)
    }

    @Test func aRefusedCodeIsARejectedLogin() async throws {
        let vault = MemoryVault()
        let session = login(LoginTransport(exchangeStatus: 401), vault: vault)
        let authenticator = FakeAuthenticator(callback: .success(try #require(URL(string: "makarra://auth/finish?code=used")))) { _ in }
        #expect(await session.signInWithBrowser(using: authenticator, deviceName: "Oscar") == .rejected)
        #expect(vault.stored == nil)
        #expect(session.state == .signedOut)
    }
}
