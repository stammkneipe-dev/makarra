import Foundation

extension Endpoint where Response == EntitlementResponse {
    /// The tier with billing's signed proof (ADR-018). The server asks billing on every call.
    static var entitlement: Self { Endpoint(.get, ["api", "entitlement"]) }
}

extension Endpoint where Response == GoldPack {
    /// The Gold font pack; the server re-checks the tier and answers 403 below Plus.
    static var goldPack: Self { Endpoint(.get, ["api", "entitlement", "assets", "gold"]) }
}
