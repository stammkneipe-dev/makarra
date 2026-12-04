import { WorkerEntrypoint } from "cloudflare:workers";

/**
 * stammkneipe-billing's `Billing` entrypoint for the tests (ADR-018). The tier follows the Ory id's
 * prefix, so each test picks its user's tier by subject: `plus-`, `premium-`, `vip-`, anything else
 * `none`. `down-` throws like an unreachable Worker, `broken-` answers outside the contract. The
 * proof is not a JWS: it echoes subject and audience, so a test sees what Makarra asked for.
 *
 * Auxiliary Workers load plain JavaScript without module resolution, so this file imports nothing
 * beyond the runtime.
 */

type Tier = "none" | "plus" | "premium" | "vip";

interface Answer {
  readonly tier: Tier;
  readonly proof: string;
  readonly expiresAt: string;
}

const TIERS: readonly Exclude<Tier, "none">[] = ["plus", "premium", "vip"];

const DAY_MS = 86_400_000;

function tierOf(oryId: string): Tier {
  return TIERS.find((tier) => oryId.startsWith(tier + "-")) ?? "none";
}

export class BillingDouble extends WorkerEntrypoint {
  public entitlement(oryId: string, audience: string): Answer | { readonly tier: string } {
    if (oryId.startsWith("down-")) throw new Error("billing down");

    if (oryId.startsWith("broken-")) return { tier: "gold" };

    return {
      tier: tierOf(oryId),
      proof: "test-proof." + oryId + "." + audience,
      expiresAt: new Date(Date.now() + DAY_MS).toISOString(),
    };
  }
}
