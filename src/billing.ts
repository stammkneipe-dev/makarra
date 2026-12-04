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
}

type BillingAnswer = Readonly<{ tier: Tier; proof: string; expiresAt: string | number | Date }>;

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
