import { Hono } from "hono";
import type { Granted } from "../billing";
import { billingEntitlement } from "../billing";
import { findOryIdentityId } from "../db/ory-identity";
import { tierCovers } from "../domain/tiers";
import { errorBody } from "../http";
import { codeRoutes } from "./codes";
import type { Entitlement } from "../types";
import type { TrainingEnv } from "./training-support";
import { notFound, requireUser } from "./training-support";

/** The Gold pack in PREMIUM_ASSETS: one JSON document with the manifest and the font (ADR-018). */
export const GOLD_PACK_KEY = "makarra/gold/pack.json";

const BILLING_UNAVAILABLE = errorBody("internal", "The billing service is unreachable. Try again.");

const NO_TIER = errorBody("forbidden", "This needs the Plus tier or higher.");

const PRIVATE = "private, no-store";

type EntitlementEnv = Readonly<Pick<Env, "DB" | "BILLING" | "OIDC_ORY_ISSUER">>;

type Lookup =
  | { readonly kind: "unlinked" }
  | { readonly kind: "unavailable" }
  | { readonly kind: "ok"; readonly oryId: string; readonly value: Granted };

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Fetcher and D1Database are runtime binding types; no readonly mapping of them is the binding again.
async function lookup(env: EntitlementEnv, userId: string): Promise<Lookup> {
  const oryId = await findOryIdentityId(env.DB, env.OIDC_ORY_ISSUER, userId);

  if (oryId === undefined) return { kind: "unlinked" };

  const result = await billingEntitlement(env, oryId);

  return result.kind === "ok" ? { kind: "ok", oryId, value: result.value } : result;
}

function entitlementBody(found: Exclude<Lookup, { kind: "unavailable" }>): Entitlement {
  if (found.kind === "unlinked") return { tier: "none" };

  const { tier, proof, expiresAt } = found.value;

  return { tier, proof, expires_at: expiresAt, ory_id: found.oryId };
}

/** `GET /api/entitlement`, the Gold pack, and `POST /api/codes/redeem`. Billing is asked on every request, never cached. */
export function entitlementRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.use("/api/entitlement/*", requireUser);

  // Codes ask the same billing Worker; mounted here so the app's entry stays small.
  app.route("/", codeRoutes());

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/entitlement", async (c) => {
    const found = await lookup(c.env, c.get("userId"));

    c.header("Cache-Control", PRIVATE);

    if (found.kind === "unavailable") return c.json(BILLING_UNAVAILABLE, 503);

    return c.json(entitlementBody(found));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/entitlement/assets/gold", async (c) => {
    const found = await lookup(c.env, c.get("userId"));

    c.header("Cache-Control", PRIVATE);

    if (found.kind === "unavailable") return c.json(BILLING_UNAVAILABLE, 503);

    if (found.kind === "unlinked" || !tierCovers(found.value.tier, "plus"))
      return c.json(NO_TIER, 403);

    const pack = await c.env.PREMIUM_ASSETS.get(GOLD_PACK_KEY);

    if (pack === null) return c.json(notFound("asset pack"), 404);

    return new Response(pack.body, {
      headers: {
        "content-type": "application/json",
        "cache-control": PRIVATE,
        etag: pack.httpEtag,
      },
    });
  });

  return app;
}
