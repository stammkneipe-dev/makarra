import { progressPhotoRowSchema, progressPhotoSchema } from "../photo-schemas";
import type { PhotoPose, ProgressPhoto, ProgressPhotoRow } from "../photo-types";
import type { DateString } from "../types";

const PHOTO_COLUMNS = "id, taken_on, pose, content_type, bytes, notes, created_at";

const PHOTO_ROW_COLUMNS = PHOTO_COLUMNS + ", object_key";

/** Newest taken_on first, then newest upload, so one page is stable. */
export async function listPhotos(
  db: Readonly<D1Database>,
  userId: string,
  limit: number,
  pose: PhotoPose | undefined,
): Promise<ProgressPhoto[]> {
  const result =
    pose === undefined
      ? await db
          .prepare(
            "SELECT " +
              PHOTO_COLUMNS +
              " FROM progress_photos WHERE user_id = ?1 ORDER BY taken_on DESC, created_at DESC LIMIT ?2",
          )
          .bind(userId, limit)
          .all()
      : await db
          .prepare(
            "SELECT " +
              PHOTO_COLUMNS +
              " FROM progress_photos WHERE user_id = ?1 AND pose = ?2" +
              " ORDER BY taken_on DESC, created_at DESC LIMIT ?3",
          )
          .bind(userId, pose, limit)
          .all();

  const photos: ProgressPhoto[] = [];

  for (const raw of result.results) photos.push(progressPhotoSchema.parse(raw));

  return photos;
}

/** Every metadata row of the user, oldest first; the account export reads them. */
export async function allPhotos(
  db: Readonly<D1Database>,
  userId: string,
): Promise<ProgressPhoto[]> {
  const result = await db
    .prepare(
      "SELECT " +
        PHOTO_COLUMNS +
        " FROM progress_photos WHERE user_id = ?1 ORDER BY taken_on, created_at",
    )
    .bind(userId)
    .all();

  const photos: ProgressPhoto[] = [];

  for (const raw of result.results) photos.push(progressPhotoSchema.parse(raw));

  return photos;
}

/** One pose's photos inside an optional date range, oldest first; compare takes the ends. */
export async function photosBetween(
  db: Readonly<D1Database>,
  userId: string,
  pose: PhotoPose,
  from: DateString | undefined,
  to: DateString | undefined,
): Promise<ProgressPhoto[]> {
  const clauses = ["user_id = ?1", "pose = ?2"];
  const values: (string | number)[] = [userId, pose];

  if (from !== undefined) {
    values.push(from);
    clauses.push("taken_on >= ?" + String(values.length));
  }

  if (to !== undefined) {
    values.push(to);
    clauses.push("taken_on <= ?" + String(values.length));
  }

  const result = await db
    .prepare(
      "SELECT " +
        PHOTO_COLUMNS +
        " FROM progress_photos WHERE " +
        clauses.join(" AND ") +
        " ORDER BY taken_on, created_at",
    )
    .bind(...values)
    .all();

  const photos: ProgressPhoto[] = [];

  for (const raw of result.results) photos.push(progressPhotoSchema.parse(raw));

  return photos;
}

export async function findPhoto(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<ProgressPhoto | undefined> {
  const raw = await db
    .prepare("SELECT " + PHOTO_COLUMNS + " FROM progress_photos WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .first();

  return raw === null ? undefined : progressPhotoSchema.parse(raw);
}

/** The row with its object key, for the file download and the delete. */
export async function findPhotoRow(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<ProgressPhotoRow | undefined> {
  const raw = await db
    .prepare("SELECT " + PHOTO_ROW_COLUMNS + " FROM progress_photos WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .first();

  return raw === null ? undefined : progressPhotoRowSchema.parse(raw);
}

export async function insertPhoto(
  db: Readonly<D1Database>,
  row: Readonly<ProgressPhotoRow>,
  userId: string,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO progress_photos (id, user_id, taken_on, pose, content_type, bytes, object_key, notes, created_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)",
    )
    .bind(
      row.id,
      userId,
      row.taken_on,
      row.pose,
      row.content_type,
      row.bytes,
      row.object_key,
      row.notes,
      row.created_at,
    )
    .run();
}

export async function deletePhotoRow(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<void> {
  await db
    .prepare("DELETE FROM progress_photos WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .run();
}
