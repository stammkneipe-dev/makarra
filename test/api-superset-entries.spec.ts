import { describe, expect, it } from "vitest";

import {
  BENCH,
  entryAt,
  logPair,
  numbersOf,
  refusalPath,
  ROW,
  ROWER,
  sessionJson,
  SQUAT,
  target,
} from "./superset-flow";
import { EntrySchema, send, StrengthSchema, userToken } from "./training-flow";

const FOUR_AND_SQUAT = [...[BENCH, ROW, BENCH, ROW].map((id) => target(id, 1)), target(SQUAT)];

async function readNumbers(token: string, sessionId: string): Promise<(number | null)[]> {
  const response = await send(token, "GET", "/api/sessions/" + sessionId);

  return numbersOf(StrengthSchema.parse(await response.json()).exercises);
}

describe("superset entry patches", () => {
  it("joins a group", async () => {
    const token = await userToken("ss-join");
    const session = await logPair(token);
    const path = "/api/session-exercises/" + entryAt(session, 2);
    const joined = await send(token, "PATCH", path, '{"superset":1}');

    expect(EntrySchema.parse(await joined.json()).superset).toBe(1);
  });

  it("leaves a group with null", async () => {
    const token = await userToken("ss-leave");
    const session = await logPair(token);
    const path = "/api/session-exercises/" + entryAt(session, 0);

    expect((await send(token, "PATCH", path, '{"superset":null}')).status).toBe(200);
    expect(await readNumbers(token, session.id)).toEqual([null, 1, null]);
  });
});

describe("superset entry rules", () => {
  it("refuses a fifth member", async () => {
    const token = await userToken("ss-patch-five");
    const created = await send(token, "POST", "/api/sessions", sessionJson(FOUR_AND_SQUAT));
    const session = StrengthSchema.parse(await created.json());
    const path = "/api/session-exercises/" + entryAt(session, 4);

    expect(await refusalPath(token, "PATCH", path, '{"superset":1}')).toEqual({
      status: 400,
      path: "exercises.4.superset",
    });
  });

  it("refuses a superset number on an appended cardio entry", async () => {
    const token = await userToken("ss-append");
    const session = await logPair(token);
    const body = JSON.stringify({ exercise_id: ROWER, superset: 1, sets: [{ duration_s: 300 }] });
    const path = "/api/sessions/" + session.id + "/exercises";

    expect(await refusalPath(token, "POST", path, body)).toEqual({
      status: 400,
      path: "exercises.3.superset",
    });
  });
});
