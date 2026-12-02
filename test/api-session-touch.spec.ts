import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import {
  createStrength,
  GLOBAL_EXERCISE_ID,
  send,
  StrengthSchema,
  userToken,
} from "./training-flow";

const STALE = "2026-01-01T00:00:00.000Z";

type ChildWrite = (
  sessionId: string,
  entryId: string,
  setId: string,
) => readonly [string, string, string?];

/** Every child write that must mark its session as edited. */
const CHILD_WRITES: readonly ChildWrite[] = [
  (_session, _entry, set) => ["PATCH", "/api/sets/" + set, JSON.stringify({ reps: 9 })],
  (_session, _entry, set) => ["DELETE", "/api/sets/" + set],
  (_session, entry) => [
    "POST",
    "/api/session-exercises/" + entry + "/sets",
    JSON.stringify({ reps: 3, weight_kg: 50 }),
  ],
  (_session, entry) => [
    "PATCH",
    "/api/session-exercises/" + entry,
    JSON.stringify({ notes: "Pause" }),
  ],
  (session) => [
    "POST",
    "/api/sessions/" + session + "/exercises",
    JSON.stringify({ exercise_id: GLOBAL_EXERCISE_ID, sets: [] }),
  ],
  (_session, entry) => ["DELETE", "/api/session-exercises/" + entry],
];

/** Runs the write against a fresh session whose updated_at is stale, and reads updated_at back. */
async function touchedBy(token: string, write: ChildWrite): Promise<string> {
  const session = await createStrength(token, "2026-11-20");
  const entryId = z.string().parse(session.exercises[0]?.id);
  const setId = z.string().parse(session.exercises[0]?.sets[0]?.id);

  await env.DB.prepare("UPDATE sessions_data SET updated_at = ?2 WHERE id = ?1")
    .bind(session.id, STALE)
    .run();

  const [method, path, body] = write(session.id, entryId, setId);
  const response = await send(token, method, path, body);

  if (!response.ok) return method + " " + path + " failed";

  const read = await send(token, "GET", "/api/sessions/" + session.id);

  return StrengthSchema.parse(await read.json()).updated_at;
}

describe("session touch", () => {
  it("bumps updated_at of the session on every set and entry write", async () => {
    const token = await userToken("touch-children");
    const stamps = await Promise.all(CHILD_WRITES.map((write) => touchedBy(token, write)));

    for (const stamp of stamps) expect(stamp).toMatch(/^\d{4}-\d{2}-\d{2}T/u);
    expect(stamps).not.toContain(STALE);
  });
});
