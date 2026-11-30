import { identityExportRowSchema, profileRowSchema, userRowSchema } from "../schemas";
import type { Identity, Profile, User } from "../types";

export type ProfileSettings = Readonly<
  Pick<Profile, "display_name" | "height_cm" | "weekly_strength_target">
>;

export type ProfileChanges = Readonly<{
  display_name?: string | undefined;
  height_cm?: number | null | undefined;
  weekly_strength_target?: number | undefined;
}>;

export async function findUser(
  db: Readonly<D1Database>,
  userId: string,
): Promise<User | undefined> {
  const raw = await db
    .prepare("SELECT id, email, created_at FROM users WHERE id = ?1")
    .bind(userId)
    .first();

  return raw === null ? undefined : userRowSchema.parse(raw);
}

/** The profile with the user's newest weigh-in folded in. */
export async function findProfile(
  db: Readonly<D1Database>,
  userId: string,
): Promise<Profile | undefined> {
  const raw = await db
    .prepare(
      "SELECT p.display_name, p.height_cm, p.weekly_strength_target," +
        " b.measured_on AS latest_measured_on, b.weight_kg AS latest_weight_kg" +
        " FROM profiles p LEFT JOIN bodyweight b ON b.id = (" +
        "SELECT id FROM bodyweight WHERE user_id = ?1 ORDER BY measured_on DESC LIMIT 1)" +
        " WHERE p.user_id = ?1",
    )
    .bind(userId)
    .first();

  if (raw === null) return undefined;

  const row = profileRowSchema.parse(raw);

  return {
    display_name: row.display_name,
    height_cm: row.height_cm,
    weekly_strength_target: row.weekly_strength_target,
    latest_bodyweight:
      row.latest_measured_on === null || row.latest_weight_kg === null
        ? null
        : { measured_on: row.latest_measured_on, weight_kg: row.latest_weight_kg },
  };
}

/** Omitted fields keep their value. */
export async function updateProfile(
  db: Readonly<D1Database>,
  profile: ProfileSettings,
  userId: string,
  changes: ProfileChanges,
  nowIso: string,
): Promise<void> {
  await db
    .prepare(
      "UPDATE profiles SET display_name = ?2, height_cm = ?3, weekly_strength_target = ?4," +
        " updated_at = ?5 WHERE user_id = ?1",
    )
    .bind(
      userId,
      changes.display_name ?? profile.display_name,
      changes.height_cm === undefined ? profile.height_cm : changes.height_cm,
      changes.weekly_strength_target ?? profile.weekly_strength_target,
      nowIso,
    )
    .run();
}

export async function listIdentities(
  db: Readonly<D1Database>,
  userId: string,
): Promise<Identity[]> {
  const result = await db
    .prepare(
      "SELECT issuer, subject, email FROM auth_identities WHERE user_id = ?1 ORDER BY linked_at",
    )
    .bind(userId)
    .all();

  const identities: Identity[] = [];

  for (const raw of result.results) identities.push(identityExportRowSchema.parse(raw));

  return identities;
}

/**
 * Deleting the users row cascades to every owned row, including the api token and
 * login sessions that could still reach the account.
 */
export async function deleteUser(db: Readonly<D1Database>, userId: string): Promise<void> {
  await db.prepare("DELETE FROM users WHERE id = ?1").bind(userId).run();
}
