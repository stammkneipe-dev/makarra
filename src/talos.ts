import { z } from "zod";
import type { GateResult, IdentityGate } from "./identity-gate";
import { gateJson, gateSend } from "./identity-gate";

/**
 * Ory Talos v26.2.0 admin API, reached through the identity gate. Keys are `stk_v1_<id>_<check>` in
 * Base58 and live one year (identity/config/talos/talos.yaml). Makarra issues them with
 * `actor_id` = its own user id and the scope `makarra`, so a verified key names its user directly.
 * Every field Makarra reads is in the schemas below; proto3 JSON drops false and empty values, so
 * they default instead of being required.
 */
const BASE58 = "[1-9A-HJ-NP-Za-km-z]";

export const talosKeySchema = z
  .string()
  .regex(new RegExp(`^stk_v1_${BASE58}{40,80}_${BASE58}{40,50}$`, "u"));

/** Talos key ids are UUIDs and go into a gate path; the gate's revoke route accepts only these. */
export const talosKeyIdSchema = z
  .string()
  .regex(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/u);

const MAKARRA_SCOPE = "makarra";

const verifyResponseSchema = z.object({
  is_valid: z.boolean().default(false),
  actor_id: z.string().default(""),
  key_id: z.string().default(""),
  scopes: z.array(z.string()).default([]),
  expire_time: z.string().optional(),
});

const issuedKeySchema = z.object({
  key_id: talosKeyIdSchema,
  name: z.string().default(""),
  actor_id: z.string().default(""),
  scopes: z.array(z.string()).readonly().default([]),
  status: z.string().default("KEY_STATUS_UNSPECIFIED"),
  create_time: z.string(),
  expire_time: z.string().optional(),
  last_used_time: z.string().optional(),
  update_time: z.string().optional(),
});

const issueResponseSchema = z.object({ issued_api_key: issuedKeySchema, secret: talosKeySchema });

const listResponseSchema = z.object({ issued_api_keys: z.array(issuedKeySchema).default([]) });

export type TalosKeyStatus = "active" | "revoked" | "expired";

export interface TalosKey {
  readonly keyId: string;
  readonly name: string;
  readonly status: TalosKeyStatus;
  readonly createdAt: string;
  readonly expiresAt: string | null;
  readonly lastUsedAt: string | null;
  readonly revokedAt: string | null;
}

export interface IssuedTalosKey {
  readonly key: TalosKey;
  readonly secret: string;
}

export type TalosVerdict =
  | {
      readonly valid: true;
      readonly userId: string;
      readonly keyId: string;
      readonly expiresAt: string | null;
    }
  | { readonly valid: false };

function keyStatus(status: string): TalosKeyStatus {
  if (status === "KEY_STATUS_REVOKED") return "revoked";

  if (status === "KEY_STATUS_EXPIRED") return "expired";

  return "active";
}

function talosKey(raw: Readonly<z.infer<typeof issuedKeySchema>>): TalosKey {
  const status = keyStatus(raw.status);

  return {
    keyId: raw.key_id,
    name: raw.name,
    status,
    createdAt: raw.create_time,
    expiresAt: raw.expire_time ?? null,
    lastUsedAt: raw.last_used_time ?? null,
    revokedAt: status === "revoked" ? (raw.update_time ?? raw.create_time) : null,
  };
}

export async function verifyTalosKey(
  gate: IdentityGate,
  key: string,
): Promise<GateResult<TalosVerdict>> {
  const result = await gateJson(
    gate,
    "POST",
    "/v2alpha1/admin/apiKeys:verify",
    verifyResponseSchema,
    JSON.stringify({ credential: key }),
  );

  if (result.kind === "unavailable") return result;

  const body = result.value;

  if (!body.is_valid || body.actor_id === "" || !body.scopes.includes(MAKARRA_SCOPE))
    return { kind: "ok", value: { valid: false } };

  return {
    kind: "ok",
    value: {
      valid: true,
      userId: body.actor_id,
      keyId: body.key_id,
      expiresAt: body.expire_time ?? null,
    },
  };
}

export async function issueTalosKey(
  gate: IdentityGate,
  userId: string,
  name: string,
): Promise<GateResult<IssuedTalosKey>> {
  const result = await gateJson(
    gate,
    "POST",
    "/v2alpha1/admin/issuedApiKeys",
    issueResponseSchema,
    JSON.stringify({
      name,
      actor_id: userId,
      scopes: [MAKARRA_SCOPE],
      metadata: { app: "makarra", name },
    }),
  );

  if (result.kind === "unavailable") return result;

  return {
    kind: "ok",
    value: { key: talosKey(result.value.issued_api_key), secret: result.value.secret },
  };
}

/** The user's Makarra keys, newest first; keys of other apps on the same actor are left out. */
export async function listTalosKeys(
  gate: IdentityGate,
  userId: string,
): Promise<GateResult<TalosKey[]>> {
  const query = new URLSearchParams({ filter: `actor_id="${userId}"`, page_size: "200" });

  const result = await gateJson(
    gate,
    "GET",
    "/v2alpha1/admin/issuedApiKeys?" + query.toString(),
    listResponseSchema,
  );

  if (result.kind === "unavailable") return result;

  const keys: TalosKey[] = [];

  for (const raw of result.value.issued_api_keys)
    if (raw.actor_id === userId && raw.scopes.includes(MAKARRA_SCOPE)) keys.push(talosKey(raw));

  return {
    kind: "ok",
    value: keys.toSorted((a, b) => b.createdAt.localeCompare(a.createdAt)),
  };
}

/** The gate passes the custom method only as `%3A`; a literal `:` after the id is a 404 in v26.2.0. */
export function revokeTalosKey(gate: IdentityGate, keyId: string): Promise<GateResult<true>> {
  return gateSend(
    gate,
    "POST",
    "/v2alpha1/admin/issuedApiKeys/" + keyId + "%3Arevoke",
    JSON.stringify({ reason: "REVOCATION_REASON_SUPERSEDED" }),
  );
}
