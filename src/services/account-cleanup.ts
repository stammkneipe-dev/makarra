import { revokeAllTalosKeys } from "../api-keys";
import type { IdentityGate } from "../identity-gate";
import { forgetUserShares } from "../keto";

/**
 * Best effort after the D1 delete: an orphaned tuple grants nothing, the id never returns, and a
 * Talos key without its D1 user gets a 401. Tier tuples stay: billing owns them, and they belong
 * to the stammkneipe.dev (Ory) identity, which outlives the Makarra account.
 */
export async function forgetUserAccess(
  gate: Readonly<IdentityGate>,
  userId: string,
): Promise<void> {
  await Promise.all([forgetUserShares(gate, userId), revokeAllTalosKeys(gate, userId)]);
}
