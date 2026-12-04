import Foundation

/// The tiers of stammkneipe-billing (ADR-018); each includes the ones before it. `none` on the wire.
enum Tier: String, Sendable, Equatable, Comparable, CaseIterable {
    case free = "none"
    case plus
    case premium
    case vip

    private var rank: Int {
        switch self {
        case .free: 0
        case .plus: 1
        case .premium: 2
        case .vip: 3
        }
    }

    static func < (lhs: Tier, rhs: Tier) -> Bool { lhs.rank < rhs.rank }
}

/// `Entitlement` from `GET /api/entitlement`. The app trusts none of it on its own: only a proof
/// that `ProofVerifier` accepts for `oryID` unlocks anything. `tier` stays a string, so a tier this
/// build does not know decodes and simply unlocks nothing.
struct EntitlementResponse: Decodable, Sendable, Equatable {
    let tier: String
    let proof: String?
    let expiresAt: Date?
    let oryID: String?

    enum CodingKeys: String, CodingKey {
        case tier
        case proof
        case expiresAt = "expires_at"
        case oryID = "ory_id"
    }
}

/// `GoldPack` from `GET /api/entitlement/assets/gold`: the display font of the Gold overlay.
struct GoldPack: Decodable, Sendable, Equatable {
    struct Font: Decodable, Sendable, Equatable {
        let postscriptName: String
        let license: String?
        let data: Data

        enum CodingKeys: String, CodingKey {
            case postscriptName = "postscript_name"
            case license
            case data
        }
    }

    let version: Int
    let font: Font
}
