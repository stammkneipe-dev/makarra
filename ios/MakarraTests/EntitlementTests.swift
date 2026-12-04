import CryptoKit
import Foundation
import Testing
@testable import Makarra

/// Signs proofs like stammkneipe-billing does, with a key that exists only in these tests.
private struct TestSigner {
    let privateKey = P256.Signing.PrivateKey()

    var key: EntitlementKey {
        let raw = privateKey.publicKey.rawRepresentation
        return EntitlementKey(x: Base64URL.encode(raw.prefix(32)), y: Base64URL.encode(raw.suffix(32)))
    }

    func proof(
        sub: String = "ory-henry",
        aud: String = "makarra",
        iss: String = ProofVerifier.issuer,
        tier: String = "plus",
        exp: Date = now.addingTimeInterval(86_400),
        alg: String = "ES256",
        kid: String?? = .none
    ) throws -> String {
        // `.none` is this signer's own kid, `.some(nil)` leaves the kid out.
        let header = switch kid ?? key.kid {
        case .some(let kid): #"{"alg":"\#(alg)","kid":"\#(kid)"}"#
        case .none: #"{"alg":"\#(alg)"}"#
        }
        let claims = #"{"iss":"\#(iss)","sub":"\#(sub)","aud":"\#(aud)","tier":"\#(tier)","iat":\#(Int(now.timeIntervalSince1970)),"exp":\#(Int(exp.timeIntervalSince1970))}"#
        let input = Base64URL.encode(Data(header.utf8)) + "." + Base64URL.encode(Data(claims.utf8))
        let signature = try privateKey.signature(for: Data(input.utf8))
        return input + "." + Base64URL.encode(signature.rawRepresentation)
    }
}

private let now = Date(timeIntervalSince1970: 1_796_000_000)

private func response(_ proof: String?, oryID: String? = "ory-henry", tier: String = "vip") -> EntitlementResponse {
    EntitlementResponse(tier: tier, proof: proof, expiresAt: nil, oryID: oryID)
}

struct ProofVerifierTests {
    private let signer = TestSigner()
    var verifier: ProofVerifier { ProofVerifier(keys: [signer.key]) }

    @Test func acceptsAValidProof() throws {
        let verified = try verifier.verify(try signer.proof(tier: "premium"), oryID: "ory-henry", now: now)
        #expect(verified.tier == .premium)
        #expect(verified.expiresAt == now.addingTimeInterval(86_400))
    }

    @Test func rejectsAnotherAccountsProof() throws {
        #expect(throws: ProofRejection.wrongSubject) {
            try verifier.verify(try signer.proof(sub: "ory-someone"), oryID: "ory-henry", now: now)
        }
    }

    @Test func rejectsAnotherAppsProof() throws {
        #expect(throws: ProofRejection.wrongAudience) {
            try verifier.verify(try signer.proof(aud: "fennra"), oryID: "ory-henry", now: now)
        }
    }

    @Test func rejectsAnExpiredProof() throws {
        let proof = try signer.proof(exp: now)
        #expect(throws: ProofRejection.expired) { try verifier.verify(proof, oryID: "ory-henry", now: now) }
    }

    @Test func rejectsAProofSignedByAnotherKey() throws {
        let forged = try TestSigner().proof()
        #expect(throws: ProofRejection.unknownKey) { try verifier.verify(forged, oryID: "ory-henry", now: now) }
    }

    @Test func rejectsEditedClaims() throws {
        let parts = try signer.proof(tier: "plus").split(separator: ".").map(String.init)
        let claims = #"{"iss":"https://billing.stammkneipe.dev","sub":"ory-henry","aud":"makarra","tier":"vip","iat":0,"exp":9999999999}"#
        let edited = [parts[0], Base64URL.encode(Data(claims.utf8)), parts[2]].joined(separator: ".")
        #expect(throws: ProofRejection.badSignature) { try verifier.verify(edited, oryID: "ory-henry", now: now) }
    }

    @Test func rejectsOtherAlgorithmsAndIssuers() throws {
        #expect(throws: ProofRejection.unsupportedHeader) {
            try verifier.verify(try signer.proof(alg: "none"), oryID: "ory-henry", now: now)
        }
        #expect(throws: ProofRejection.wrongIssuer) {
            try verifier.verify(try signer.proof(iss: "https://evil.example"), oryID: "ory-henry", now: now)
        }
        #expect(throws: ProofRejection.malformed) { try verifier.verify("a.b", oryID: "ory-henry", now: now) }
    }

    @Test func trustedKeysAreBillingsPublishedKeys() throws {
        #expect(EntitlementKey.active.publicKey != nil)
        #expect(EntitlementKey.active.kid == "P7dGjtS7Gf0swmspM2NqA-FdDie8aq_zhcmy7BqXiV8")
        #expect(EntitlementKey.standby.publicKey != nil)
        #expect(EntitlementKey.standby.kid == "RDxHa1D2VygK-PNXeP5dt3MGOQbN3APXW8XTlljjqzo")
        #expect(EntitlementKey.trusted.map(\.kid) == [EntitlementKey.active.kid, EntitlementKey.standby.kid])
        #expect(throws: ProofRejection.unknownKey) {
            try ProofVerifier().verify(try signer.proof(), oryID: "ory-henry", now: now)
        }
        #expect(throws: ProofRejection.badSignature) {
            try ProofVerifier().verify(try signer.proof(kid: EntitlementKey.standby.kid), oryID: "ory-henry", now: now)
        }
    }

    @Test func decodesTheServerAnswer() throws {
        let json = #"{"tier":"plus","proof":"x.y.z","expires_at":"2026-12-05T20:00:00.000Z","ory_id":"ory-henry"}"#
        let decoded = try MakarraJSON.decode(EntitlementResponse.self, from: Data(json.utf8))
        #expect(decoded.oryID == "ory-henry")
        let unlinked = try MakarraJSON.decode(EntitlementResponse.self, from: Data(#"{"tier":"none"}"#.utf8))
        #expect(unlinked.proof == nil)
    }
}

/// Billing signs with the active key until the operator swaps it with the standby key.
struct ProofRotationTests {
    private let active = TestSigner()
    private let standby = TestSigner()
    var verifier: ProofVerifier { ProofVerifier(keys: [active.key, standby.key]) }

    @Test func acceptsTheActiveKey() throws {
        #expect(try verifier.verify(try active.proof(), oryID: "ory-henry", now: now).tier == .plus)
    }

    @Test func acceptsTheStandbyKey() throws {
        #expect(try verifier.verify(try standby.proof(tier: "vip"), oryID: "ory-henry", now: now).tier == .vip)
    }

    @Test func rejectsAnUnknownKid() throws {
        let proof = try TestSigner().proof()
        #expect(throws: ProofRejection.unknownKey) { try verifier.verify(proof, oryID: "ory-henry", now: now) }
    }

    @Test func rejectsAMissingKid() throws {
        let proof = try active.proof(kid: .some(nil))
        #expect(throws: ProofRejection.unknownKey) { try verifier.verify(proof, oryID: "ory-henry", now: now) }
    }

    @Test func rejectsTheActiveKidSignedByTheStandbyKey() throws {
        let proof = try standby.proof(kid: active.key.kid)
        #expect(throws: ProofRejection.badSignature) { try verifier.verify(proof, oryID: "ory-henry", now: now) }
    }
}

struct GoldGateTests {
    private let signer = TestSigner()
    var verifier: ProofVerifier { ProofVerifier(keys: [signer.key]) }

    @Test(arguments: ["plus", "premium", "vip"])
    func unlocksFromPlus(tier: String) throws {
        let decision = GoldDecision.decide(response(try signer.proof(tier: tier)), verifier: verifier, now: now)
        guard case .unlocked(let proof) = decision else { Issue.record("locked: \(decision)"); return }
        #expect(proof.tier.rawValue == tier)
    }

    @Test func staysLockedForASignedNone() throws {
        let decision = GoldDecision.decide(response(try signer.proof(tier: "none")), verifier: verifier, now: now)
        #expect(decision == .locked(.tierTooLow))
    }

    @Test func ignoresTheUnsignedTier() throws {
        // The server's tier field says vip; only the signed claim counts.
        #expect(GoldDecision.decide(response(nil, tier: "vip"), verifier: verifier, now: now) == .locked(.noProof))
        let decision = GoldDecision.decide(response(try signer.proof(tier: "none"), tier: "vip"), verifier: verifier, now: now)
        #expect(decision == .locked(.tierTooLow))
    }

    @Test func staysLockedWithoutAnOryIdentity() throws {
        let decision = GoldDecision.decide(response(try signer.proof(), oryID: nil), verifier: verifier, now: now)
        #expect(decision == .locked(.noProof))
    }

    @Test func staysLockedForAnotherAccountsProof() throws {
        let decision = GoldDecision.decide(response(try signer.proof(sub: "ory-friend")), verifier: verifier, now: now)
        #expect(decision == .locked(.rejected(.wrongSubject)))
    }

    @Test func goldIsAlwaysListed() {
        #expect(ShareStyle.allCases.last == .gold)
        #expect(ShareStyle.gold.title == "Gold")
    }
}
