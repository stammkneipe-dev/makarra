import CryptoKit
import Foundation

/// A public key that signs entitlement proofs (ADR-018): one EC P-256 JWK of stammkneipe-billing.
/// `kid` is derived, not stored, so a typo in `x` or `y` can never pass with a matching kid.
struct EntitlementKey: Sendable {
    let x: String
    let y: String

    /// Billing's active key when this build was made (`ENTITLEMENT_SIGNING_JWK`), kid
    /// `P7dGjtS7Gf0swmspM2NqA-FdDie8aq_zhcmy7BqXiV8`.
    static let active = EntitlementKey(
        x: "WabCe4ieVwxz5lsPWZZFHSe4gq5QNna99B-8Z8VkTRU",
        y: "hTK4-1z2T8-ubUOR3xMvg6WxeNE7PyXAKJPoYBzgFR4"
    )

    /// Billing's standby key (`ENTITLEMENT_SIGNING_JWK_NEXT`), kid
    /// `RDxHa1D2VygK-PNXeP5dt3MGOQbN3APXW8XTlljjqzo`. It signs after billing swaps the two secrets.
    static let standby = EntitlementKey(
        x: "mtyoPsEq1y6PO2y4bFiCZcl-293qdv0cqLMyMF2wA5A",
        y: "CVgeZe5WK1dJ40fnu3ZFVUcmZM7btCJpj2r9cu2mLkI"
    )

    /// Both keys from `https://billing.stammkneipe.dev/.well-known/jwks.json`. After a rotation
    /// (stammkneipe-billing README, "Schlüsselrotation") the new build carries the then active and the
    /// new standby key; update the kid tests in EntitlementTests with them.
    static let trusted = [active, standby]

    /// Nil when `x` or `y` is not a point on P-256.
    var publicKey: P256.Signing.PublicKey? {
        guard let x = Base64URL.decode(x), let y = Base64URL.decode(y), x.count == 32, y.count == 32 else { return nil }
        return try? P256.Signing.PublicKey(rawRepresentation: x + y)
    }

    /// RFC 7638 thumbprint: SHA-256 over the required members in lexicographic order, no whitespace.
    var kid: String {
        let canonical = #"{"crv":"P-256","kty":"EC","x":"\#(x)","y":"\#(y)"}"#
        return Base64URL.encode(Data(SHA256.hash(data: Data(canonical.utf8))))
    }
}

/// Base64 with the URL alphabet and without padding, as JOSE writes it.
enum Base64URL {
    static func decode(_ text: some StringProtocol) -> Data? {
        guard text.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") }) else { return nil }
        var base64 = text.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        let remainder = base64.count % 4
        guard remainder != 1 else { return nil }
        if remainder > 0 { base64 += String(repeating: "=", count: 4 - remainder) }
        return Data(base64Encoded: base64)
    }

    static func encode(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }
}
