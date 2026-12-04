import CryptoKit
import Foundation

/// A proof the app checked itself: signed by billing, for this account, for Makarra, not expired.
struct VerifiedProof: Sendable, Equatable {
    let tier: Tier
    let expiresAt: Date
}

enum ProofRejection: Error, Sendable, Equatable {
    case malformed
    case unsupportedHeader
    /// No `kid`, or one this build does not trust.
    case unknownKey
    case badSignature
    case wrongIssuer
    case wrongSubject
    case wrongAudience
    case expired
    case unknownTier
}

/// Checks billing's compact JWS (ADR-018): ES256 with the built-in key named by the header `kid`,
/// `iss`, `sub` = the user's own Ory id, `aud` = `makarra`, `exp` in the future. The tier comes only
/// out of a checked proof.
struct ProofVerifier: Sendable {
    static let issuer = "https://billing.stammkneipe.dev"
    static let audience = "makarra"

    let keys: [EntitlementKey]

    init(keys: [EntitlementKey] = EntitlementKey.trusted) {
        self.keys = keys
    }

    private struct Header: Decodable {
        let alg: String
        let kid: String?
    }

    /// `aud` may be one string or an array (RFC 7519, 4.1.3).
    private enum Audience: Decodable {
        case one(String)
        case many([String])

        init(from decoder: any Decoder) throws {
            let container = try decoder.singleValueContainer()
            if let one = try? container.decode(String.self) {
                self = .one(one)
            } else {
                self = .many(try container.decode([String].self))
            }
        }

        func contains(_ value: String) -> Bool {
            switch self {
            case .one(let one): one == value
            case .many(let many): many.contains(value)
            }
        }
    }

    private struct Claims: Decodable {
        let iss: String
        let sub: String
        let aud: Audience
        let tier: String
        let exp: Double
    }

    func verify(_ proof: String, oryID: String, now: Date) throws(ProofRejection) -> VerifiedProof {
        let parts = proof.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 3,
              let headerData = Base64URL.decode(parts[0]),
              let claimsData = Base64URL.decode(parts[1]),
              let signatureData = Base64URL.decode(parts[2]),
              let header = try? JSONDecoder().decode(Header.self, from: headerData)
        else { throw .malformed }

        guard header.alg == "ES256" else { throw .unsupportedHeader }
        // The kid only picks the key; the signature check below is what trusts it.
        guard let kid = header.kid, let key = keys.first(where: { $0.kid == kid }) else { throw .unknownKey }
        guard let publicKey = key.publicKey,
              let signature = try? P256.Signing.ECDSASignature(rawRepresentation: signatureData),
              publicKey.isValidSignature(signature, for: Data((parts[0] + "." + parts[1]).utf8))
        else { throw .badSignature }

        // Only signed bytes are parsed past this point.
        guard let claims = try? JSONDecoder().decode(Claims.self, from: claimsData) else { throw .malformed }
        guard claims.iss == Self.issuer else { throw .wrongIssuer }
        guard !oryID.isEmpty, claims.sub == oryID else { throw .wrongSubject }
        guard claims.aud.contains(Self.audience) else { throw .wrongAudience }
        let expiresAt = Date(timeIntervalSince1970: claims.exp)
        guard expiresAt > now else { throw .expired }
        guard let tier = Tier(rawValue: claims.tier) else { throw .unknownTier }
        return VerifiedProof(tier: tier, expiresAt: expiresAt)
    }
}
