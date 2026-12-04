import Foundation
import Observation

/// Whether Gold is unlocked, decided only from a proof this build verified (ADR-018).
enum GoldDecision: Sendable, Equatable {
    case locked(LockReason)
    case unlocked(VerifiedProof)

    enum LockReason: Sendable, Equatable {
        /// No Ory identity, or billing gave no proof.
        case noProof
        case rejected(ProofRejection)
        /// A valid proof for a tier below Plus.
        case tierTooLow
    }

    /// `sub` is checked against `ory_id` of the same answer, so a proof copied from another account
    /// never unlocks this one. The server answer's `tier` is ignored: only the signed claim counts.
    static func decide(_ response: EntitlementResponse, verifier: ProofVerifier, now: Date) -> GoldDecision {
        guard let proof = response.proof, let oryID = response.oryID else { return .locked(.noProof) }
        let verified: VerifiedProof
        do {
            verified = try verifier.verify(proof, oryID: oryID, now: now)
        } catch {
            return .locked(.rejected(error))
        }
        return verified.tier >= .plus ? .unlocked(verified) : .locked(.tierTooLow)
    }
}

/// The Gold overlay's access for one sign-in. Nothing here is persisted: the verified proof lives in
/// memory until its `exp`, and the font pack in Caches is deleted on expiry, sign-out, or a lock.
@MainActor
@Observable
final class EntitlementStore {
    enum Access: Equatable {
        case unknown
        case locked
        /// `fontName` is the registered Gold font; nil falls back to Helvetica Neue.
        case unlocked(expiresAt: Date, fontName: String?)
    }

    private(set) var access: Access = .unknown
    @ObservationIgnored private let verifier: ProofVerifier
    @ObservationIgnored private let cache: GoldPackCache
    @ObservationIgnored private var loading = false

    init(verifier: ProofVerifier = ProofVerifier(), cache: GoldPackCache = GoldPackCache()) {
        self.verifier = verifier
        self.cache = cache
    }

    /// Asks the server, verifies the proof, and fetches the pack only after the proof passed.
    func refresh(using app: LoginState, now: Date = Date()) async {
        guard !loading else { return }
        loading = true
        defer { loading = false }
        guard let response = try? await app.send(.entitlement) else {
            // Offline keeps a still valid unlock; an unknown state stays locked.
            expireIfNeeded(now: now)
            if access == .unknown { access = .locked }
            return
        }
        switch GoldDecision.decide(response, verifier: verifier, now: now) {
        case .locked:
            lock()
        case .unlocked(let proof):
            let fontName = await font(using: app, expiresAt: proof.expiresAt, now: now)
            access = .unlocked(expiresAt: proof.expiresAt, fontName: fontName)
        }
    }

    /// Locks once the proof's `exp` has passed; the share editor calls this before each export.
    func expireIfNeeded(now: Date = Date()) {
        if case .unlocked(let expiresAt, _) = access, expiresAt <= now { lock() }
    }

    func isUnlocked(now: Date = Date()) -> Bool {
        expireIfNeeded(now: now)
        if case .unlocked = access { return true }
        return false
    }

    /// Sign-out: the next account starts locked and without the old pack.
    func reset() {
        cache.purge()
        access = .unknown
    }

    private func lock() {
        cache.purge()
        access = .locked
    }

    /// A cached pack of this proof's lifetime, or a fresh download. A missing pack (404 until Henry
    /// uploads one) or an unreadable font leaves the Helvetica Neue fallback.
    private func font(using app: LoginState, expiresAt: Date, now: Date) async -> String? {
        if let cached = cache.cachedFont(now: now) { return cached }
        guard let pack = try? await app.send(.goldPack) else { return nil }
        return cache.store(pack, expiresAt: expiresAt)
    }
}
