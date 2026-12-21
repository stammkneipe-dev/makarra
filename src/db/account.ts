import { z } from "zod";
import { jointsFromColumn } from "../joint-schemas";
import type { LimitedJoint } from "../joint-types";
import {
  enabledPlatesSchema,
  identityExportRowSchema,
  plateColorsSchema,
  profileRowSchema,
  userRowSchema,
} from "../schemas";
import type { Identity, Profile, User } from "../types";

export type ProfileSettings = Readonly<
  Pick<
    Profile,
    | "display_name"
    | "height_cm"
    | "weekly_strength_target"
    | "bar_weight_kg"
    | "enabled_plates_kg"
    | "plate_colors"
    | "limited_joints"
  >
>;

export type ProfileChanges = Readonly<{
  display_name?: string | undefined;
  height_cm?: number | null | undefined;
  weekly_strength_target?: number | undefined;
  bar_weight_kg?: number | undefined;
  enabled_plates_kg?: readonly number[] | undefined;
  plate_colors?: Partial<Readonly<Record<string, string>>> | undefined;
  limited_joints?: readonly LimitedJoint[] | undefined;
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
      "SELECT p.display_name, p.height_cm, p.weekly_strength_target, p.bar_weight_kg, p.enabled_plates_kg, p.plate_colors, p.limited_joints," +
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
    bar_weight_kg: row.bar_weight_kg,
    enabled_plates_kg: enabledPlatesSchema.parse(JSON.parse(row.enabled_plates_kg)),
    plate_colors: plateColorsSchema.parse(JSON.parse(row.plate_colors)),
    limited_joints: jointsFromColumn(row.limited_joints),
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
        " bar_weight_kg = ?5, enabled_plates_kg = ?6, plate_colors = ?7, limited_joints = ?8," +
        " updated_at = ?9 WHERE user_id = ?1",
    )
    .bind(
      userId,
      changes.display_name ?? profile.display_name,
      changes.height_cm === undefined ? profile.height_cm : changes.height_cm,
      changes.weekly_strength_target ?? profile.weekly_strength_target,
      changes.bar_weight_kg ?? profile.bar_weight_kg,
      JSON.stringify(changes.enabled_plates_kg ?? profile.enabled_plates_kg),
      JSON.stringify(plateColorsSchema.parse(changes.plate_colors ?? profile.plate_colors)),
      JSON.stringify(changes.limited_joints ?? profile.limited_joints),
      nowIso,
    )
    .run();
}

/** The marked joints of a user, or none when there is no profile row. */
export async function findLimitedJoints(
  db: Readonly<D1Database>,
  userId: string,
): Promise<readonly LimitedJoint[]> {
  const raw = await db
    .prepare("SELECT limited_joints FROM profiles WHERE user_id = ?1")
    .bind(userId)
    .first();

  if (raw === null) return [];

  const row = z.object({ limited_joints: z.string() }).parse(raw);

  return jointsFromColumn(row.limited_joints);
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
