import { measurementPointRowSchema, measurementRowSchema } from "../measurement-schemas";
import type { Measurement, MeasurementKind, MeasurementPoint } from "../measurement-types";
import type { DateString } from "../types";

const MEASUREMENT_SELECT =
  "SELECT id, measured_on, kind, value_cm, notes, created_at FROM measurements";

/** Newest measured_on first, then kind name, so one page is stable. */
export async function listMeasurements(
  db: Readonly<D1Database>,
  userId: string,
  limit: number,
  kind: MeasurementKind | undefined,
): Promise<Measurement[]> {
  const result =
    kind === undefined
      ? await db
          .prepare(
            MEASUREMENT_SELECT + " WHERE user_id = ?1 ORDER BY measured_on DESC, kind LIMIT ?2",
          )
          .bind(userId, limit)
          .all()
      : await db
          .prepare(
            MEASUREMENT_SELECT +
              " WHERE user_id = ?1 AND kind = ?2 ORDER BY measured_on DESC LIMIT ?3",
          )
          .bind(userId, kind, limit)
          .all();

  const entries: Measurement[] = [];

  for (const raw of result.results) entries.push(measurementRowSchema.parse(raw));

  return entries;
}

/** Every row of the user, oldest measured_on first; the account export reads them. */
export async function allMeasurements(
  db: Readonly<D1Database>,
  userId: string,
): Promise<Measurement[]> {
  const result = await db
    .prepare(MEASUREMENT_SELECT + " WHERE user_id = ?1 ORDER BY measured_on, kind")
    .bind(userId)
    .all();

  const entries: Measurement[] = [];

  for (const raw of result.results) entries.push(measurementRowSchema.parse(raw));

  return entries;
}

/** One kind's points with from <= measured_on <= to, oldest first, as the trend expects them. */
export async function measurementsBetween(
  db: Readonly<D1Database>,
  userId: string,
  kind: MeasurementKind,
  from: DateString,
  to: DateString,
): Promise<MeasurementPoint[]> {
  const result = await db
    .prepare(
      "SELECT id, measured_on, value_cm, notes FROM measurements" +
        " WHERE user_id = ?1 AND kind = ?2 AND measured_on BETWEEN ?3 AND ?4 ORDER BY measured_on",
    )
    .bind(userId, kind, from, to)
    .all();

  const points: MeasurementPoint[] = [];

  for (const raw of result.results) points.push(measurementPointRowSchema.parse(raw));

  return points;
}

export async function findMeasurement(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<Measurement | undefined> {
  const raw = await db
    .prepare(MEASUREMENT_SELECT + " WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .first();

  return raw === null ? undefined : measurementRowSchema.parse(raw);
}

export async function findMeasurementOn(
  db: Readonly<D1Database>,
  measuredOn: DateString,
  kind: MeasurementKind,
  userId: string,
): Promise<Measurement | undefined> {
  const raw = await db
    .prepare(MEASUREMENT_SELECT + " WHERE measured_on = ?1 AND kind = ?2 AND user_id = ?3")
    .bind(measuredOn, kind, userId)
    .first();

  return raw === null ? undefined : measurementRowSchema.parse(raw);
}

/** Returns false when the user already has a row of that kind on that date. */
export async function insertMeasurement(
  db: Readonly<D1Database>,
  entry: Readonly<Measurement>,
  userId: string,
): Promise<boolean> {
  const result = await db
    .prepare(
      "INSERT INTO measurements (id, user_id, measured_on, kind, value_cm, notes, created_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7) ON CONFLICT (user_id, measured_on, kind) DO NOTHING",
    )
    .bind(
      entry.id,
      userId,
      entry.measured_on,
      entry.kind,
      entry.value_cm,
      entry.notes,
      entry.created_at,
    )
    .run();

  return result.meta.changes === 1;
}

/** Returns false when the new date and kind are taken by another row of the user. */
export async function updateMeasurement(
  db: Readonly<D1Database>,
  entry: Readonly<Measurement>,
  userId: string,
): Promise<boolean> {
  const result = await db
    .prepare(
      "UPDATE OR IGNORE measurements SET measured_on = ?3, kind = ?4, value_cm = ?5, notes = ?6" +
        " WHERE id = ?1 AND user_id = ?2",
    )
    .bind(entry.id, userId, entry.measured_on, entry.kind, entry.value_cm, entry.notes)
    .run();

  return result.meta.changes === 1;
}

export async function deleteMeasurement(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<void> {
  await db
    .prepare("DELETE FROM measurements WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .run();
}
