import { markTalosKeyRevoked } from "./db/talos-keys";
import type { ApiTokenRow } from "./db/users";
import { findApiToken, listApiTokens, revokeApiToken } from "./db/users";
import type { GateResult, IdentityGate } from "./identity-gate";
import type { TalosKey } from "./talos";
import { issueTalosKey, listTalosKeys, revokeTalosKey, talosKeyIdSchema } from "./talos";
import type { ApiTokenInfo } from "./types";

/**
 * A user's API keys of both kinds (#81): new keys are `stk_` keys in Talos, older `ft_` tokens
 * stay in D1 and keep working. One list, one revoke; the id says which store a key lives in.
 */

export type CreatedApiToken = ApiTokenInfo & { readonly token: string };

/** `partial` is true while the gate is down: only the D1 tokens are listed then. */
export interface ApiTokenList {
  readonly tokens: ApiTokenInfo[];
  readonly partial: boolean;
}

export type TokenRevocation = "revoked" | "not_found" | "unavailable";

/** The legacy token's public id is its stored SHA-256 hash, which discloses nothing usable. */
function legacyTokenInfo(row: Readonly<ApiTokenRow>): ApiTokenInfo {
  return {
    id: row.tokenHash,
    name: row.name,
    created_at: row.createdAt,
    last_used_at: row.lastUsedAt,
    revoked_at: row.revokedAt,
    kind: "legacy",
    expires_at: null,
  };
}

function talosTokenInfo(key: Readonly<TalosKey>): ApiTokenInfo {
  return {
    id: key.keyId,
    name: key.name,
    created_at: key.createdAt,
    last_used_at: key.lastUsedAt,
    revoked_at: key.revokedAt,
    kind: "talos",
    expires_at: key.expiresAt,
  };
}

/** Newest first, both kinds mixed. */
export async function userApiTokens(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  userId: string,
): Promise<ApiTokenList> {
  const [legacy, talos] = await Promise.all([
    listApiTokens(db, userId),
    listTalosKeys(gate, userId),
  ]);

  const tokens = legacy.map((row) => legacyTokenInfo(row));

  if (talos.kind === "ok") for (const key of talos.value) tokens.push(talosTokenInfo(key));

  return {
    tokens: tokens.toSorted((a: Readonly<ApiTokenInfo>, b: Readonly<ApiTokenInfo>) =>
      b.created_at.localeCompare(a.created_at),
    ),
    partial: talos.kind === "unavailable",
  };
}

/** Issues an `stk_` key; the value is in the answer exactly once and nowhere in D1. */
export async function createApiToken(
  gate: IdentityGate,
  userId: string,
  name: string,
): Promise<GateResult<CreatedApiToken>> {
  const issued = await issueTalosKey(gate, userId, name);

  if (issued.kind === "unavailable") return issued;

  return { kind: "ok", value: { ...talosTokenInfo(issued.value.key), token: issued.value.secret } };
}

async function revokeLegacyToken(
  db: Readonly<D1Database>,
  userId: string,
  id: string,
  nowIso: string,
): Promise<TokenRevocation> {
  const row = await findApiToken(db, id, userId);

  if (row === undefined) return "not_found";

  if (row.revokedAt === null) await revokeApiToken(db, id, nowIso);

  return "revoked";
}

/**
 * Revokes every active Makarra key of a deleted account in Talos. Best effort, like the Keto
 * cleanup: the D1 cache rows are already gone with the user, so the bearer check refuses the keys
 * either way; this only stops Talos from calling them valid.
 */
export async function revokeAllTalosKeys(gate: IdentityGate, userId: string): Promise<void> {
  const keys = await listTalosKeys(gate, userId);

  if (keys.kind === "unavailable") return;

  await Promise.all(
    keys.value
      .filter((key) => key.status === "active")
      .map((key) => revokeTalosKey(gate, key.keyId)),
  );
}

/**
 * Revokes one of the user's keys. For a Talos key, ownership is checked against the user's own
 * list, and the D1 cache refuses the key before Talos is told, so it stops working here at once.
 */
export async function revokeUserApiToken(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  userId: string,
  id: string,
): Promise<TokenRevocation> {
  const nowIso = new Date().toISOString();
  const talosId = talosKeyIdSchema.safeParse(id);

  if (!talosId.success) return revokeLegacyToken(db, userId, id, nowIso);

  const keys = await listTalosKeys(gate, userId);

  if (keys.kind === "unavailable") return "unavailable";

  const key = keys.value.find((candidate) => candidate.keyId === talosId.data);

  if (key === undefined) return "not_found";

  await markTalosKeyRevoked(db, key.keyId, nowIso);

  if (key.status === "revoked") return "revoked";

  const revoked = await revokeTalosKey(gate, key.keyId);

  return revoked.kind === "ok" ? "revoked" : "unavailable";
}
