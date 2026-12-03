import { z } from "zod";
import type { ShareResource } from "../share-types";

/** An invite link to share one or both areas read-only; the code itself is never stored. */
export interface ShareInvitationRow {
  readonly codeHash: string;
  readonly ownerUserId: string;
  readonly ownerName: string;
  readonly resources: ShareResource[];
  readonly expiresAt: string;
  readonly consumedAt: string | null;
}

const invitationRowSchema = z.object({
  code_hash: z.string(),
  owner_user_id: z.string(),
  owner_name: z.string(),
  training: z.union([z.literal(0), z.literal(1)]),
  bodyweight: z.union([z.literal(0), z.literal(1)]),
  expires_at: z.string(),
  consumed_at: z.string().nullable(),
});

function resourcesOf(row: Readonly<z.infer<typeof invitationRowSchema>>): ShareResource[] {
  const resources: ShareResource[] = [];

  if (row.training === 1) resources.push("training");

  if (row.bodyweight === 1) resources.push("bodyweight");

  return resources;
}

export async function insertShareInvitation(
  db: Readonly<D1Database>,
  invitation: Readonly<{
    codeHash: string;
    ownerUserId: string;
    resources: readonly ShareResource[];
    createdAt: string;
    expiresAt: string;
  }>,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO share_invitations" +
        " (code_hash, owner_user_id, training, bodyweight, created_at, expires_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
    )
    .bind(
      invitation.codeHash,
      invitation.ownerUserId,
      invitation.resources.includes("training") ? 1 : 0,
      invitation.resources.includes("bodyweight") ? 1 : 0,
      invitation.createdAt,
      invitation.expiresAt,
    )
    .run();
}

/** The invitation with the owner's display name, used or not; callers decide what is still valid. */
export async function findShareInvitation(
  db: Readonly<D1Database>,
  codeHash: string,
): Promise<ShareInvitationRow | undefined> {
  const raw = await db
    .prepare(
      "SELECT i.code_hash, i.owner_user_id, p.display_name AS owner_name, i.training," +
        " i.bodyweight, i.expires_at, i.consumed_at FROM share_invitations i" +
        " JOIN profiles p ON p.user_id = i.owner_user_id WHERE i.code_hash = ?1",
    )
    .bind(codeHash)
    .first();

  if (raw === null) return undefined;

  const row = invitationRowSchema.parse(raw);

  return {
    codeHash: row.code_hash,
    ownerUserId: row.owner_user_id,
    ownerName: row.owner_name,
    resources: resourcesOf(row),
    expiresAt: row.expires_at,
    consumedAt: row.consumed_at,
  };
}

/**
 * Claims the invitation once for `viewerId`. The conditional update makes it single-use: a second
 * accept, an expired code, or the owner's own account changes no row.
 */
export async function claimShareInvitation(
  db: Readonly<D1Database>,
  codeHash: string,
  viewerId: string,
  nowIso: string,
): Promise<boolean> {
  const claimed = await db
    .prepare(
      "UPDATE share_invitations SET consumed_at = ?3, consumed_by = ?2" +
        " WHERE code_hash = ?1 AND consumed_at IS NULL AND expires_at > ?3 AND owner_user_id <> ?2",
    )
    .bind(codeHash, viewerId, nowIso)
    .run();

  return claimed.meta.changes === 1;
}

/** Undoes a claim when Keto could not take the tuple, so the link can be accepted again. */
export async function releaseShareInvitation(
  db: Readonly<D1Database>,
  codeHash: string,
): Promise<void> {
  await db
    .prepare(
      "UPDATE share_invitations SET consumed_at = NULL, consumed_by = NULL WHERE code_hash = ?1",
    )
    .bind(codeHash)
    .run();
}

/** Display names of the given users; ids without a profile (deleted accounts) are left out. */
export async function displayNames(
  db: Readonly<D1Database>,
  userIds: readonly string[],
): Promise<Map<string, string>> {
  const names = new Map<string, string>();

  if (userIds.length === 0) return names;

  const result = await db
    .prepare(
      "SELECT user_id, display_name FROM profiles WHERE user_id IN (SELECT value FROM json_each(?1))",
    )
    .bind(JSON.stringify(userIds))
    .all();

  const rowSchema = z.object({ user_id: z.string(), display_name: z.string() });

  for (const raw of result.results) {
    const row = rowSchema.parse(raw);

    names.set(row.user_id, row.display_name);
  }

  return names;
}
