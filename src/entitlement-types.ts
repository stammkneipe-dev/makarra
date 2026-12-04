/** Paid or gifted tiers from stammkneipe-billing (ADR-018); each includes the ones before it. */
export type Tier = "none" | "plus" | "premium" | "vip";

/**
 * `GET /api/entitlement`. `proof` is the billing Worker's ES256 JWS for this user and audience
 * `makarra`; the app verifies it itself and checks its `sub` against `ory_id`, so a proof of another
 * account never unlocks anything. A user without an Ory identity gets only `tier: "none"`.
 */
export type Entitlement =
  | { tier: Tier; proof: string; expires_at: string; ory_id: string }
  | { tier: "none"; proof?: never; expires_at?: never; ory_id?: never };
