import { WorkerEntrypoint } from "cloudflare:workers";

/**
 * stammkneipe-billing's `Billing` entrypoint for the tests (ADR-018). The tier follows the Ory id's
 * prefix, so each test picks its user's tier by subject: `plus-`, `premium-`, `vip-`, anything else
 * `none`. `down-` throws like an unreachable Worker, `broken-` answers outside the contract. The
 * proof is not a JWS: it echoes subject and audience, so a test sees what Makarra asked for.
 *
 * `redeem` answers by code: `MAKARRA-REVIEW` is a link, `PROGRAM-<id>` a program grant, `WHOAMI` a
 * link whose label echoes the subject. `EXPIRED`, `USED-UP` and `SLOW` refuse, `BROKEN` answers
 * outside the contract, `DOWN` throws. Anything else is unknown.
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

type Refusal = "unknown" | "expired" | "used_up" | "rate_limited";

type Redeemed =
  | { readonly ok: true; readonly kind: "link"; readonly url: string; readonly label: string }
  | {
      readonly ok: true;
      readonly kind: "program";
      readonly programId: string;
      readonly label: string;
    }
  | { readonly ok: false; readonly reason: Refusal }
  | { readonly ok: true; readonly kind: "gift" };

const REFUSALS = new Map<string, Refusal>([
  ["EXPIRED", "expired"],
  ["USED-UP", "used_up"],
  ["SLOW", "rate_limited"],
]);

const PROGRAM_PREFIX = "PROGRAM-";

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

  public redeem(subject: string, audience: string, code: string): Redeemed {
    // Billing throws on a subject that is neither an Ory id nor `<app>:<id>`.
    if (subject.trim() === "" || audience !== "makarra") throw new Error("bad subject");

    const normalized = code.trim().toUpperCase().replaceAll(" ", "");

    if (normalized === "DOWN") throw new Error("billing down");

    if (normalized === "BROKEN") return { ok: true, kind: "gift" };

    if (normalized === "MAKARRA-REVIEW")
      return { ok: true, kind: "link", url: "https://makarra.stammkneipe.dev", label: "Makarra" };

    if (normalized === "WHOAMI")
      return { ok: true, kind: "link", url: "https://example.com/whoami", label: subject };

    if (normalized.startsWith(PROGRAM_PREFIX))
      return {
        ok: true,
        kind: "program",
        programId: normalized.slice(PROGRAM_PREFIX.length).toLowerCase(),
        label: "Gift",
      };

    return { ok: false, reason: REFUSALS.get(normalized) ?? "unknown" };
  }
}
