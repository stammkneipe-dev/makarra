import { apiTokenUser, sha256Hex } from "./auth";
import { cacheVerifiedTalosKey, findCachedTalosKey, forgetTalosKey } from "./db/talos-keys";
import type { IdentityGate } from "./identity-gate";
import { talosKeySchema, verifyTalosKey } from "./talos";

/**
 * Who an API key belongs to. `unavailable` means the identity gate could not answer for a Talos key
 * Makarra has not verified recently: the key may be valid, so the client gets a 503 and keeps it.
 */
export type BearerAuth =
  | { readonly kind: "user"; readonly userId: string }
  | { readonly kind: "unauthorized" }
  | { readonly kind: "unavailable" };

const UNAUTHORIZED: BearerAuth = { kind: "unauthorized" };
const UNAVAILABLE: BearerAuth = { kind: "unavailable" };

/** A cached verification is trusted without the gate for this long. */
const FRESH_MS = 10 * 60_000;

/** While the gate is unreachable, a verification this recent still admits the key. */
export const STALE_MS = 24 * 3_600_000;

function user(userId: string): BearerAuth {
  return { kind: "user", userId };
}

/**
 * Resolves an `stk_` key. The D1 cache answers for 10 minutes; after that Talos decides through
 * the gate. A key revoked through Makarra is refused at once, even while the gate is down.
 */
async function talosKeyAuth(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  key: string,
  now: number,
): Promise<BearerAuth> {
  const keyHash = await sha256Hex(key);
  const cached = await findCachedTalosKey(db, keyHash);
  let fallback: BearerAuth = UNAVAILABLE;

  if (cached !== undefined) {
    const expired = cached.expiresAt !== null && Date.parse(cached.expiresAt) <= now;

    if (cached.revokedAt !== null || expired) return UNAUTHORIZED;

    const age = now - Date.parse(cached.verifiedAt);

    if (age < FRESH_MS) return user(cached.userId);

    if (age < STALE_MS) fallback = user(cached.userId);
  }

  const verdict = await verifyTalosKey(gate, key);

  if (verdict.kind === "unavailable") return fallback;

  if (!verdict.value.valid) {
    await forgetTalosKey(db, keyHash);

    return UNAUTHORIZED;
  }

  const stored = await cacheVerifiedTalosKey(db, {
    keyHash,
    userId: verdict.value.userId,
    talosKeyId: verdict.value.keyId,
    expiresAt: verdict.value.expiresAt,
    verifiedAt: new Date(now).toISOString(),
  });

  // Talos still knows the key of a deleted account; Makarra does not.
  return stored ? user(verdict.value.userId) : UNAUTHORIZED;
}

/** Resolves an API key of either kind: `ft_` tokens live in D1 alone, `stk_` keys in Talos. */
export async function apiKeyAuth(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  token: string,
): Promise<BearerAuth> {
  const talosKey = talosKeySchema.safeParse(token);

  if (talosKey.success) return talosKeyAuth(db, gate, talosKey.data, Date.now());

  const legacy = await apiTokenUser(db, token);

  return legacy === undefined ? UNAUTHORIZED : user(legacy.userId);
}

/** Resolves an `Authorization: Bearer …` header; see {@link apiKeyAuth}. */
export function bearerAuth(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  authorization: string | undefined,
): Promise<BearerAuth> {
  if (authorization === undefined || !authorization.startsWith("Bearer "))
    return Promise.resolve(UNAUTHORIZED);

  return apiKeyAuth(db, gate, authorization.slice("Bearer ".length));
}

/** Retry-After of the 503 for a key the gate could not vouch for. */
export const RETRY_AFTER_SECONDS = "60";
