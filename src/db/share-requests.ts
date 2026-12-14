import { z } from "zod";
import { requestSchema } from "../share-schemas";
import type { ShareResource } from "../share-types";

const pending = z.object({
  id: z.string(),
  resources: z.string().transform((text) => requestSchema.shape.resources.parse(JSON.parse(text))),
  expires_at: z.string(),
});

const preview = pending.extend({
  viewer_id: z.string(),
  display_name: z.string(),
  email: z.string(),
});

const OPEN = " claimed = 0 AND expires_at > ?1";

export async function insertRequest(
  db: Readonly<D1Database>,
  viewer: string,
  hash: string,
  resources: readonly ShareResource[],
  expires: string,
) {
  const id = crypto.randomUUID();
  await db
    .prepare(
      "INSERT INTO share_requests(id,code_hash,viewer_id,resources,expires_at) VALUES(?,?,?,?,?)",
    )
    .bind(id, hash, viewer, JSON.stringify(resources), expires)
    .run();

  return id;
}

export async function pendingRequests(db: Readonly<D1Database>, viewer: string) {
  const rows = await db
    .prepare(
      "SELECT id,resources,expires_at FROM share_requests WHERE" +
        OPEN +
        " AND viewer_id=?2 ORDER BY expires_at",
    )
    .bind(new Date().toISOString(), viewer)
    .all();

  return pending.array().parse(rows.results);
}

export async function requestPreview(db: Readonly<D1Database>, hash: string, athlete: string) {
  const row = await db
    .prepare(
      "SELECT r.id,r.resources,r.expires_at,r.viewer_id,p.display_name,u.email FROM share_requests r JOIN users u ON u.id=r.viewer_id JOIN profiles p ON p.user_id=r.viewer_id WHERE" +
        OPEN +
        " AND code_hash=?2 AND viewer_id<>?3",
    )
    .bind(new Date().toISOString(), hash, athlete)
    .first();

  return preview.nullable().parse(row);
}

export async function withdrawRequest(db: Readonly<D1Database>, viewer: string, id: string) {
  const result = await db
    .prepare("DELETE FROM share_requests WHERE" + OPEN + " AND viewer_id=?2 AND id=?3")
    .bind(new Date().toISOString(), viewer, id)
    .run();

  return result.meta.changes === 1;
}

export async function claimRequest(db: Readonly<D1Database>, hash: string, athlete: string) {
  const result = await db
    .prepare(
      "UPDATE share_requests SET claimed=1 WHERE" + OPEN + " AND code_hash=?2 AND viewer_id<>?3",
    )
    .bind(new Date().toISOString(), hash, athlete)
    .run();

  return result.meta.changes === 1;
}

export async function releaseRequest(db: Readonly<D1Database>, hash: string) {
  await db.prepare("UPDATE share_requests SET claimed=0 WHERE code_hash=?").bind(hash).run();
}
