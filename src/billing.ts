import { z } from "zod";
import type { Tier } from "./types";

/**
 * stammkneipe-billing over the BILLING service binding (ADR-018). Billing owns every entitlement
 * and signs the proof; Makarra only passes it on and re-checks the tier for the Gold pack. The RPC
 * result crosses a repository boundary, so it is parsed like any other input.
 */
const AUDIENCE = "makarra";

/** The billing Worker's `Billing` entrypoint as the contract describes it. */
interface BillingRpc extends Rpc.WorkerEntrypointBranded {
  entitlement(oryId: string, audience: string): Promise<BillingAnswer>;
  redeem(subject: string, audience: string, code: string): Promise<RedeemAnswer>;
}

type BillingAnswer = Readonly<{ tier: Tier; proof: string; expiresAt: string | number | Date }>;

type RedeemAnswer = Readonly<
  | { ok: true; kind: "link"; url: string; label: string }
  | { ok: true; kind: "program"; programId: string; label: string }
  | { ok: false; reason: "unknown" | "expired" | "used_up" | "rate_limited" }
>;

// wrangler types cannot read stammkneipe-billing's sources and types BILLING as a bare Service.
// Env extends the generated base, so it may narrow the binding to the Billing entrypoint's RPC.
declare global {
  interface Env {
    BILLING: Fetcher<BillingRpc>;
  }

  namespace Cloudflare {
    interface Env {
      BILLING: Fetcher<BillingRpc>;
    }
  }
}

export type BillingBinding = Readonly<Pick<Env, "BILLING">>;

export interface Granted {
  readonly tier: Tier;
  readonly proof: string;
  readonly expiresAt: string;
}

export type BillingResult =
  | { readonly kind: "ok"; readonly value: Granted }
  | { readonly kind: "unavailable" };

function isoOf(epochMs: number): string {
  return new Date(epochMs).toISOString();
}

/** ISO 8601, a Date (structured clone keeps it), or JWT-style epoch seconds. */
const expiresAtSchema = z.union([
  z.iso.datetime({ offset: true }).transform((value) => isoOf(Date.parse(value))),
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Zod hands the parsed Date to the transform; Date has no readonly form.
  z.date().transform((value) => isoOf(value.getTime())),
  z
    .number()
    .int()
    .positive()
    .transform((seconds) => isoOf(seconds * 1000)),
]);

const answerSchema = z.object({
  tier: z.enum(["none", "plus", "premium", "vip"]),
  proof: z.string().min(1),
  expiresAt: expiresAtSchema,
});

/** The tier and proof for one Ory identity; any failure or contract break is "unavailable". */
export async function billingEntitlement(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Fetcher is the runtime's binding type; no readonly mapping of it is a Fetcher again.
  env: BillingBinding,
  oryId: string,
): Promise<BillingResult> {
  try {
    const parsed = answerSchema.safeParse(await env.BILLING.entitlement(oryId, AUDIENCE));

    if (parsed.success) return { kind: "ok", value: parsed.data };

    console.warn("billing entitlement", "unexpected answer");
  } catch {
    console.warn("billing entitlement", "unreachable");
  }

  return { kind: "unavailable" };
}

const redeemSchema = z.union([
  z.object({
    ok: z.literal(true),
    kind: z.literal("link"),
    url: z.url({ protocol: /^https$/u }),
    label: z.string().min(1),
  }),
  z.object({
    ok: z.literal(true),
    kind: z.literal("program"),
    programId: z.string().min(1),
    label: z.string().min(1),
  }),
  z.object({
    ok: z.literal(false),
    reason: z.enum(["unknown", "expired", "used_up", "rate_limited"]),
  }),
]);

export type Redemption =
  | { readonly kind: "link"; readonly url: string; readonly label: string }
  | { readonly kind: "program"; readonly programId: string; readonly label: string }
  | {
      readonly kind: "refused";
      readonly reason: "unknown" | "expired" | "used_up" | "rate_limited";
    }
  | { readonly kind: "unavailable" };

/** A code redeemed for one subject; a throw (bad subject, Worker down) or contract break is "unavailable". */
export async function billingRedeem(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Fetcher is the runtime's binding type; no readonly mapping of it is a Fetcher again.
  env: BillingBinding,
  subject: string,
  code: string,
): Promise<Redemption> {
  try {
    const parsed = redeemSchema.safeParse(await env.BILLING.redeem(subject, AUDIENCE, code));

    if (parsed.success) {
      const answer = parsed.data;

      if (!answer.ok) return { kind: "refused", reason: answer.reason };

      return answer.kind === "link"
        ? { kind: "link", url: answer.url, label: answer.label }
        : { kind: "program", programId: answer.programId, label: answer.label };
    }

    console.warn("billing redeem", "unexpected answer");
  } catch {
    console.warn("billing redeem", "unreachable");
  }

  return { kind: "unavailable" };
}
