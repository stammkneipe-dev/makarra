import { z } from "zod";
import { berlinToday } from "../domain/dates";

type DB = Readonly<D1Database>;

const DAY = 86400000;
export const DAILY = 50;
const GLOBAL = 1000;
const RATE = 5;

export async function reserve(db: DB, user: string, id: string, now: number): Promise<boolean> {
  const result = await db
    .prepare(`INSERT OR IGNORE INTO ai_usage(user_id,day,created,request_id)
 SELECT ?1,?2,?3,?4 WHERE
 (SELECT count(*) FROM ai_usage WHERE day=?2 AND user_id=?1) < ?5 AND
 (SELECT count(*) FROM ai_usage WHERE day=?2) < ?6 AND
 (SELECT count(*) FROM ai_usage WHERE user_id=?1 AND created>?3-60000) < ?7`)
    .bind(user, berlinToday(now), now, id, DAILY, GLOBAL, RATE)
    .run();

  return result.meta.changes === 1;
}

export async function remaining(db: DB, user: string, now: number): Promise<number> {
  const row = await db
    .prepare(`SELECT min(?3-count(CASE WHEN user_id=?1 THEN 1 END),?4-count(*)) AS left_today
 FROM ai_usage WHERE day=?2`)
    .bind(user, berlinToday(now), DAILY, GLOBAL)
    .first();

  return z.object({ left_today: z.number() }).parse(row).left_today;
}

export async function consented(
  db: DB,
  user: string,
  provider: string,
  since = Number.MAX_SAFE_INTEGER,
): Promise<boolean> {
  return (
    (await db
      .prepare("SELECT 1 FROM ai_consent WHERE user_id=? AND provider=? AND granted<=?")
      .bind(user, provider, since)
      .first()) !== null
  );
}

export async function consent(
  db: DB,
  user: string,
  provider: string | null,
  now: number,
): Promise<void> {
  const remove = db
    .prepare("DELETE FROM ai_consent WHERE user_id=? AND provider IS NOT ?")
    .bind(user, provider);

  if (provider === null) {
    await remove.run();

    return;
  }

  await db.batch([
    remove,
    db.prepare("INSERT OR IGNORE INTO ai_consent VALUES(?,?,?)").bind(user, provider, now),
  ]);
}

const turn = z.object({ message: z.string(), reply: z.string() });

export async function history(db: DB, user: string, now: number): Promise<z.infer<typeof turn>[]> {
  const rows = await db
    .prepare(
      "SELECT message,reply FROM ai_turns WHERE user_id=? AND created>? ORDER BY created DESC,rowid DESC LIMIT 20",
    )
    .bind(user, now - 30 * DAY)
    .all();

  return z.array(turn).parse(rows.results).toReversed();
}

export async function clearHistory(db: DB, user: string): Promise<void> {
  await db.batch([
    db.prepare("DELETE FROM ai_turns WHERE user_id=?").bind(user),
    db.prepare("DELETE FROM ai_actions WHERE user_id=?").bind(user),
  ]);
}

export async function record(
  db: DB,
  user: string,
  provider: string,
  entry: Readonly<{ id: string; now: number; message: string; reply: string }>,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO ai_turns SELECT user_id,?,?,?,? FROM ai_consent WHERE user_id=? AND provider=? AND granted<=?",
    )
    .bind(entry.id, entry.now, entry.message, entry.reply, user, provider, entry.now)
    .run();
}

export async function propose(
  db: DB,
  user: string,
  digest: string,
  payload: string,
  now: number,
): Promise<void> {
  await db
    .prepare("INSERT INTO ai_actions(digest,user_id,expires,payload) VALUES(?,?,?,?)")
    .bind(digest, user, now + 900000, payload)
    .run();
}

/** Only the latest card may supply context. Closing a revision must not revive its predecessor. */
export async function pendingProposal(db: DB, user: string, now: number): Promise<string | null> {
  const row = await db
    .prepare(
      `SELECT payload FROM (
         SELECT payload,state FROM ai_actions WHERE user_id=? AND expires>?
         ORDER BY expires DESC,rowid DESC LIMIT 1
       ) WHERE state='pending'`,
    )
    .bind(user, now)
    .first();

  return z.object({ payload: z.string() }).nullable().parse(row)?.payload ?? null;
}

export async function claim(
  db: DB,
  user: string,
  digest: string,
  now: number,
  dismiss: boolean,
): Promise<string | null> {
  const row = await db
    .prepare(
      `UPDATE ai_actions SET state=? WHERE digest=? AND user_id=? AND expires>? AND state='pending' RETURNING payload`,
    )
    .bind(dismiss ? "dismissed" : "claimed", digest, user, now)
    .first();

  return z.object({ payload: z.string() }).nullable().parse(row)?.payload ?? null;
}

export async function completed(
  db: DB,
  user: string,
  digest: string,
  now: number,
  mark: boolean,
): Promise<boolean> {
  if (mark)
    await db
      .prepare(
        "UPDATE ai_actions SET state='done',payload='' WHERE digest=? AND user_id=? AND state='claimed'",
      )
      .bind(digest, user)
      .run();

  return (
    (await db
      .prepare(
        "SELECT 1 FROM ai_actions WHERE digest=? AND user_id=? AND expires>? AND state='done'",
      )
      .bind(digest, user, now)
      .first()) !== null
  );
}

export async function sweepCoach(db: DB, now: number): Promise<void> {
  await db.batch([
    db.prepare("DELETE FROM ai_turns WHERE created<=?").bind(now - 30 * DAY),
    db.prepare("DELETE FROM ai_actions WHERE expires<=?").bind(now),
    db.prepare("DELETE FROM ai_usage WHERE created<=?").bind(now - 2 * DAY),
  ]);
}
