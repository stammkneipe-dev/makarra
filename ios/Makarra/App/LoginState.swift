import Foundation
import Observation

/// The token login, per docs/ios/plan.md section 2. Holds whether a token is stored, verifies a pasted
/// one against `GET /api/profile`, and drops the token on Abmelden or on any `401`.
@MainActor
@Observable
final class LoginState {
    enum State: Equatable {
        case signedOut
        case signedIn(Profile)
    }

    enum PasteFailure: Error, Equatable {
        case notAToken
        case rejected
        case unreachable
        case keychain
    }

    private(set) var state: State = .signedOut
    private let vault: any TokenVault
    private let makeClient: @Sendable (any TokenSource) -> APIClient

    init(
        vault: any TokenVault = KeychainTokenStore(),
        makeClient: @escaping @Sendable (any TokenSource) -> APIClient = { APIClient(server: .configured, tokens: $0) }
    ) {
        self.vault = vault
        self.makeClient = makeClient
    }

    var client: APIClient { makeClient(vault) }

    var server: APIServer { client.server }

    /// Whether a well-formed token is stored. Intents check this before they touch the network.
    var hasToken: Bool {
        (try? vault.token()).flatMap { APIToken($0) } != nil
    }

    /// Every signed-in request goes through here, so any `401` ends the session in one place.
    func send<Response>(_ endpoint: Endpoint<Response>) async throws(APIError) -> Response {
        do {
            return try await client.send(endpoint)
        } catch {
            handle(error)
            throw error
        }
    }

    /// Deletes the account on the server, then forgets the token, which the server already killed.
    func deleteAccount(email: String) async throws(APIError) {
        let endpoint: Endpoint<Deleted>
        do {
            endpoint = try .deleteAccount(email: email)
        } catch {
            throw .invalidRequest(error.detail)
        }
        _ = try await send(endpoint)
        signOut()
    }

    /// Restores a stored token on launch. A token the server no longer accepts is removed.
    func restore() async {
        guard let stored = try? vault.token(), APIToken(stored) != nil else { return }
        switch await fetchProfile(using: vault) {
        case .success(let profile): state = .signedIn(profile)
        case .failure(.rejected): signOut()
        case .failure: break
        }
    }

    /// Verifies a pasted token before storing it, so a typo never lands in the keychain.
    func signIn(pasted raw: String) async -> PasteFailure? {
        guard let token = APIToken(raw) else { return .notAToken }
        switch await fetchProfile(using: FixedToken(value: token.value)) {
        case .success(let profile):
            do {
                try vault.save(token.value)
            } catch {
                return .keychain
            }
            state = .signedIn(profile)
            return nil
        case .failure(let failure):
            return failure
        }
    }

    func signOut() {
        try? vault.delete()
        state = .signedOut
    }

    /// Any `401` from the API means the token was revoked or deleted.
    func handle(_ error: APIError) {
        if case .unauthorized = error { signOut() }
    }

    private func fetchProfile(using tokens: any TokenSource) async -> Result<Profile, PasteFailure> {
        do {
            return .success(try await makeClient(tokens).send(.profile))
        } catch {
            if case .unauthorized = error { return .failure(.rejected) }
            return .failure(.unreachable)
        }
    }
}

/// A token that is only checked, never stored.
private struct FixedToken: TokenSource {
    let value: String

    func token() throws(TokenStoreError) -> String? { value }
}
