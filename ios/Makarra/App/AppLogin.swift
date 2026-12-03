import AuthenticationServices
import Foundation
import UIKit

/// The browser login for the app (ADR-004, ADR-015): the stammkneipe account (Ory) in `ASWebAuthenticationSession`,
/// then a one-time code from `makarra://auth/finish` traded for an app API token.
enum AppLogin {
    static let callbackScheme = "makarra"
    static let providerID = "ory"

    /// `/auth/oidc/ory/start?client=ios` on the configured server.
    static func startURL(server: APIServer) -> URL? {
        server.pageURL(.oidcStart(providerID))
            .map { $0.appending(queryItems: [URLQueryItem(name: "client", value: "ios")]) }
    }

    /// The code from `makarra://auth/finish?code=…`; nil for anything else.
    static func handoffCode(from callback: URL) -> String? {
        guard let components = URLComponents(url: callback, resolvingAgainstBaseURL: false),
              components.scheme == callbackScheme,
              components.host == "auth",
              components.path == "/finish",
              let code = components.queryItems?.first(where: { $0.name == "code" })?.value,
              !code.isEmpty
        else { return nil }
        return code
    }
}

/// `POST /auth/app/exchange`. The only token-free write; the code is the credential.
struct HandoffExchange: Encodable, Sendable {
    let code: String
    let deviceName: String

    enum CodingKeys: String, CodingKey {
        case code
        case deviceName = "device_name"
    }
}

struct IssuedToken: Decodable, Sendable {
    let token: String
}

extension Endpoint where Response == IssuedToken {
    static func exchangeHandoff(_ exchange: HandoffExchange) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["auth", "app", "exchange"], body: try MakarraJSON.encode(exchange), requiresToken: false)
    }
}

/// Shows the Ory login and returns the callback URL. A seam so tests skip the system sheet.
@MainActor
protocol WebAuthenticator {
    func authenticate(url: URL, callbackScheme: String) async throws -> URL
}

@MainActor
struct SystemWebAuthenticator: WebAuthenticator {
    private final class Anchor: NSObject, ASWebAuthenticationPresentationContextProviding {
        let window: ASPresentationAnchor

        init(window: ASPresentationAnchor) { self.window = window }

        func presentationAnchor(for _: ASWebAuthenticationSession) -> ASPresentationAnchor { window }
    }

    /// The key window of the foreground scene; the sheet attaches to it.
    private static func keyWindow() -> ASPresentationAnchor? {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }?
            .keyWindow
    }

    func authenticate(url: URL, callbackScheme: String) async throws -> URL {
        guard let window = Self.keyWindow() else { throw ASWebAuthenticationSessionError(.presentationContextNotProvided) }
        let anchor = Anchor(window: window)
        return try await withCheckedThrowingContinuation { continuation in
            let session = ASWebAuthenticationSession(url: url, callback: .customScheme(callbackScheme)) { callback, error in
                if let callback {
                    continuation.resume(returning: callback)
                } else {
                    continuation.resume(throwing: error ?? ASWebAuthenticationSessionError(.canceledLogin))
                }
            }
            session.presentationContextProvider = anchor
            // Shares the Safari cookie jar, so a live Ory session signs in without a new prompt.
            session.prefersEphemeralWebBrowserSession = false
            withExtendedLifetime(anchor) { _ = session.start() }
        }
    }
}
