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
        makeClient: @escaping @Sendable (any TokenSource) -> APIClient = { APIClient(tokens: $0) }
    ) {
        self.vault = vault
        self.makeClient = makeClient
    }

    var client: APIClient { makeClient(vault) }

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
