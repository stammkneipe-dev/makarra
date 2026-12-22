import { gymRowSchema } from "../gym-schemas";
import type { Gym } from "../gym-types";

const GYM_SELECT =
  "SELECT id, name, equipment, equipment_detail, weights, exercise_allow, exercise_deny," +
  " is_active, created_at FROM gyms";

/** The ADR-038 columns in bind order: equipment_detail, weights, exercise_allow, exercise_deny. */
function detailColumns(gym: Readonly<Gym>): [string, string, string, string] {
  return [
    JSON.stringify(gym.equipment_detail),
    JSON.stringify(gym.weights),
    JSON.stringify(gym.exercise_allow),
    JSON.stringify(gym.exercise_deny),
  ];
}

/** Active first, then by name; the settings list shows the active one on top. */
export async function listGyms(db: Readonly<D1Database>, userId: string): Promise<Gym[]> {
  const result = await db
    .prepare(GYM_SELECT + " WHERE user_id = ?1 ORDER BY is_active DESC, name, id")
    .bind(userId)
    .all();

  const gyms: Gym[] = [];

  for (const raw of result.results) gyms.push(gymRowSchema.parse(raw));

  return gyms;
}

export async function findGym(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<Gym | undefined> {
  const raw = await db
    .prepare(GYM_SELECT + " WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .first();

  return raw === null ? undefined : gymRowSchema.parse(raw);
}

export async function activeGym(
  db: Readonly<D1Database>,
  userId: string,
): Promise<Gym | undefined> {
  const raw = await db
    .prepare(GYM_SELECT + " WHERE user_id = ?1 AND is_active = 1")
    .bind(userId)
    .first();

  return raw === null ? undefined : gymRowSchema.parse(raw);
}

/** Whether the user has any gym profile, active or not; drives the first-gym default. */
export async function hasGym(db: Readonly<D1Database>, userId: string): Promise<boolean> {
  const row = await db
    .prepare("SELECT 1 FROM gyms WHERE user_id = ?1 LIMIT 1")
    .bind(userId)
    .first();

  return row !== null;
}

/** Clears the active choice without deleting profiles; idempotent for the owning user. */
export async function clearActiveGym(db: Readonly<D1Database>, userId: string): Promise<void> {
  await db
    .prepare("UPDATE gyms SET is_active = 0 WHERE user_id = ?1 AND is_active = 1")
    .bind(userId)
    .run();
}

/** Returns false when the user already has a gym with that name. */
export async function insertGym(
  db: Readonly<D1Database>,
  gym: Readonly<Gym>,
  userId: string,
): Promise<boolean> {
  const result = await db
    .prepare(
      "INSERT INTO gyms (id, user_id, name, equipment, is_active, created_at, equipment_detail," +
        " weights, exercise_allow, exercise_deny)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10) ON CONFLICT (user_id, name) DO NOTHING",
    )
    .bind(
      gym.id,
      userId,
      gym.name,
      JSON.stringify(gym.equipment),
      gym.active ? 1 : 0,
      gym.created_at,
      ...detailColumns(gym),
    )
    .run();

  return result.meta.changes === 1;
}

/** Returns false when another gym of the user already has the new name. */
export async function updateGym(
  db: Readonly<D1Database>,
  gym: Readonly<Gym>,
  userId: string,
): Promise<boolean> {
  const result = await db
    .prepare(
      "UPDATE OR IGNORE gyms SET name = ?3, equipment = ?4, equipment_detail = ?5, weights = ?6," +
        " exercise_allow = ?7, exercise_deny = ?8 WHERE id = ?1 AND user_id = ?2",
    )
    .bind(gym.id, userId, gym.name, JSON.stringify(gym.equipment), ...detailColumns(gym))
    .run();

  return result.meta.changes === 1;
}

export async function deleteGym(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<void> {
  await db.prepare("DELETE FROM gyms WHERE id = ?1 AND user_id = ?2").bind(id, userId).run();
}

/** Clears the old active gym and activates this one in one batch; false when it no longer exists. */
export async function setActiveGym(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<boolean> {
  const results = await db.batch([
    db.prepare("UPDATE gyms SET is_active = 0 WHERE user_id = ?1 AND is_active = 1").bind(userId),
    db.prepare("UPDATE gyms SET is_active = 1 WHERE id = ?1 AND user_id = ?2").bind(id, userId),
  ]);

  return results[1]?.meta.changes === 1;
}
