import type { OAuthHelpers } from "@cloudflare/workers-oauth-provider";
import { revokeAllTalosKeys } from "../api-keys";
import { identityGate } from "../identity-gate";
import { forgetUserShares } from "../keto";
import { oauthHelpers } from "../oauth";

/**
 * Best effort after the D1 delete: an orphaned tuple grants nothing, the id never returns, and a
 * Talos key without its D1 user gets a 401. Tier tuples stay: billing owns them, and they belong
 * to the stammkneipe.dev (Ory) identity, which outlives the Makarra account. OAuth grants go too,
 * or their refresh tokens keep minting /mcp access tokens for the deleted id.
 */
export async function forgetUserAccess(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the gate and the OAuth library read the runtime's mutable Env bindings.
  env: Env,
  userId: string,
): Promise<void> {
  const gate = identityGate(env);

  await Promise.all([
    forgetUserShares(gate, userId),
    revokeAllTalosKeys(gate, userId),
    revokeAllOAuthGrants(oauthHelpers(env), userId),
  ]);
}

/**
 * All pages are listed before the first revoke, so deleting keys cannot shift the cursor. Errors
 * are logged without the user id and swallowed: the account is already gone from D1.
 */
async function revokeAllOAuthGrants(oauth: Readonly<OAuthHelpers>, userId: string): Promise<void> {
  const grantIds = await listAllGrantIds(oauth, userId).catch(() => {
    console.warn("account delete: listing oauth grants failed");

    return [];
  });

  const results = await Promise.allSettled(grantIds.map((id) => oauth.revokeGrant(id, userId)));
  let failed = 0;

  for (const result of results) if (result.status === "rejected") failed += 1;

  if (failed > 0) console.warn("account delete: oauth grant revokes failed", failed);
}

async function listAllGrantIds(
  oauth: Readonly<OAuthHelpers>,
  userId: string,
  cursor?: string,
): Promise<string[]> {
  const page = await oauth.listUserGrants(userId, cursor === undefined ? {} : { cursor });
  const ids: string[] = [];

  for (const { id } of page.items) ids.push(id);

  if (page.cursor === undefined) return ids;

  return [...ids, ...(await listAllGrantIds(oauth, userId, page.cursor))];
}
