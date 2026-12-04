import { env } from "cloudflare:workers";
import { expect } from "vitest";
import { z } from "zod";

import { send, SwimSchema } from "./training-flow";

type SwimFields = Readonly<Record<string, number | string | null>>;

/** A 40-minute swim on the day, plus any extra fields. */
export async function createSwim(
  token: string,
  performedOn: string,
  extra: SwimFields = {},
): Promise<z.infer<typeof SwimSchema>> {
  const body = { type: "swim", performed_on: performedOn, duration_min: 40, ...extra };
  const response = await send(token, "POST", "/api/sessions", JSON.stringify(body));

  expect(response.status).toBe(201);

  return SwimSchema.parse(await response.json());
}

export const TypesSchema = z.object({ sessions: z.array(z.object({ type: z.string() })) });

/** The session types of GET /api/sessions with the query, in list order. */
export async function typesOf(token: string, query: string): Promise<string[]> {
  const response = await send(token, "GET", "/api/sessions" + query);

  expect(response.status).toBe(200);

  return TypesSchema.parse(await response.json()).sessions.map((session) => session.type);
}

/** Runs 0020 again on logged data: the rebuild must keep every row and reference. */
export async function rerunSwimMigration(): Promise<void> {
  const queries = env.TEST_MIGRATIONS.filter(
    (entry: Readonly<{ name: string }>) => entry.name === "0020_swim.sql",
  ).flatMap((entry: Readonly<{ queries: readonly string[] }>) => entry.queries);

  expect(queries.length).toBeGreaterThan(0);

  await env.DB.batch(queries.map((sql: string) => env.DB.prepare(sql)));
}

const CountsSchema = z.object({
  sessions: z.number(),
  entries: z.number(),
  sets: z.number(),
  linked: z.number(),
});

/** The user's sessions, entries, sets, and plans linked to a session. */
export async function trainingCounts(userId: string): Promise<z.infer<typeof CountsSchema>> {
  const row = await env.DB.prepare(
    "SELECT (SELECT count(*) FROM sessions_data WHERE user_id = ?1) AS sessions," +
      " (SELECT count(*) FROM session_exercises se JOIN sessions_data sd ON sd.id = se.session_id" +
      " WHERE sd.user_id = ?1) AS entries," +
      " (SELECT count(*) FROM sets s JOIN session_exercises se ON se.id = s.session_exercise_id" +
      " JOIN sessions_data sd ON sd.id = se.session_id WHERE sd.user_id = ?1) AS sets," +
      " (SELECT count(*) FROM plans WHERE user_id = ?1 AND session_id IS NOT NULL) AS linked",
  )
    .bind(userId)
    .first();

  return CountsSchema.parse(row);
}
