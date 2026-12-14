import Foundation

/// `Error` from openapi.json: the body of every non-2xx response.
struct ErrorBody: Codable, Sendable, Equatable {
    enum Code: String, Codable, Sendable, CaseIterable {
        case unauthorized
        /// 403: signed in, but the tier does not cover the route (ADR-018).
        case forbidden
        case validation
        case notFound = "not_found"
        case conflict
        case `internal`
        /// 426: this build is below the platform's minimum (ADR-027). Update, keep the session.
        case clientOutdated = "client_outdated"
    }

    struct Issue: Codable, Sendable, Equatable {
        let path: String
        let message: String
    }

    /// `ErrorDetails`. Every field is optional in the contract, and `details` itself may be absent.
    struct Details: Codable, Sendable, Equatable {
        let id: String?
        let reason: String?
        let issues: [Issue]?
        /// client_outdated: where to update, when the deployment configures a link.
        let storeURL: String?

        enum CodingKeys: String, CodingKey {
            case id, reason, issues
            case storeURL = "store_url"
        }
    }

    struct Payload: Codable, Sendable, Equatable {
        let code: Code
        let message: String
        let details: Details?
    }

    let error: Payload
}

/// Everything `APIClient` can throw. The first six cases mirror `error.code`.
enum APIError: Error, Sendable, Equatable {
    /// 401: missing, unknown, or revoked token.
    case unauthorized(message: String)
    /// 403: the account's tier does not unlock this (ADR-018). The token stays valid.
    case forbidden(message: String)
    /// 400: `issues` name the fields to mark in a form.
    case validation(message: String, issues: [ErrorBody.Issue])
    /// 404, including ids that belong to another user.
    case notFound(message: String, id: String?)
    /// 409: bodyweight date taken (`id` is the existing row), exercise in use, global exercise.
    case conflict(message: String, id: String?)
    /// 500.
    case server(message: String)
    /// 426: this build is below the platform's minimum (ADR-027). The session and the outbox stay.
    case clientOutdated(message: String, storeURL: URL?)
    /// 429: too many attempts, for example failed codes. Retry later.
    case rateLimited
    /// A non-2xx response whose body is not an `ErrorBody`, for example a proxy's HTML page.
    case unexpectedStatus(Int, MalformedPayload)
    /// A 2xx response whose body does not match the expected schema.
    case malformedResponse(MalformedPayload)
    /// The request never got an HTTP response.
    case transport(URLError.Code)
    /// The endpoint needs a bearer token and the keychain has none.
    case missingToken
    /// The keychain could not be read.
    case tokenStore(TokenStoreError)
    /// The request could not be built: an unencodable body or an unrepresentable URL.
    case invalidRequest(String)

    init(_ body: ErrorBody) {
        let message = body.error.message
        let details = body.error.details
        switch body.error.code {
        case .unauthorized: self = .unauthorized(message: message)
        case .forbidden: self = .forbidden(message: message)
        case .validation: self = .validation(message: message, issues: details?.issues ?? [])
        case .notFound: self = .notFound(message: message, id: details?.id)
        case .conflict: self = .conflict(message: message, id: details?.id)
        case .internal: self = .server(message: message)
        case .clientOutdated:
            self = .clientOutdated(
                message: message,
                storeURL: details?.storeURL.flatMap { URL(string: $0) }
            )
        }
    }
}
