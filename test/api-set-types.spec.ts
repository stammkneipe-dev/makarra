import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import { refusal } from "./warmup-flow";
import {
  createStrength,
  GLOBAL_EXERCISE_ID,
  send,
  SetSchema,
  StrengthSchema,
  userToken,
} from "./training-flow";

const SQUAT = "/api/exercises/" + GLOBAL_EXERCISE_ID;

type SetBody = Readonly<{
  reps: number;
  weight_kg: number;
  set_type?: string;
  rpe?: number;
  rir?: number;
}>;

function sessionBody(sets: readonly object[]): string {
  return JSON.stringify({
    type: "strength",
    performed_on: "2026-12-01",
    exercises: [{ exercise_id: GLOBAL_EXERCISE_ID, sets }],
  });
}

async function readSession(token: string, id: string): Promise<z.infer<typeof StrengthSchema>> {
  return StrengthSchema.parse(await (await send(token, "GET", "/api/sessions/" + id)).json());
}

describe("set types and effort", () => {
  it("reads an old app's set as normal with no rating", async () => {
    const token = await userToken("settype-default");
    const session = await createStrength(token, "2026-12-01");

    expect(session.exercises[0]?.sets[0]).toMatchObject({
      set_type: "normal",
      rpe: null,
      rir: null,
    });
  });

  it("reads a row written without the new columns as a normal set", async () => {
    const token = await userToken("settype-legacy-row");
    const session = await createStrength(token, "2026-12-01");
    const entryId = z.string().parse(session.exercises[0]?.id);

    await env.DB.prepare(
      "INSERT INTO sets (id, session_exercise_id, set_number, reps, weight_kg, warmup)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
    )
      .bind("legacy-set", entryId, 9, 5, 50, 0)
      .run();

    const read = await readSession(token, session.id);

    expect(read.exercises[0]?.sets.at(-1)).toMatchObject({
      id: "legacy-set",
      set_type: "normal",
      rpe: null,
      rir: null,
    });
  });
});

describe("set types and effort", () => {
  it("stores set type, RPE and RIR from a session and an append", async () => {
    const token = await userToken("settype-crud");

    const response = await send(
      token,
      "POST",
      "/api/sessions",
      sessionBody([
        { reps: 8, weight_kg: 60, set_type: "drop", rpe: 8.5, rir: 2 },
        { reps: 5, weight_kg: 80, set_type: "failure", rpe: 10 },
      ]),
    );

    const created = StrengthSchema.parse(await response.json());
    const entry = created.exercises[0];

    expect(entry?.sets.map((set) => [set.set_type, set.rpe, set.rir])).toEqual([
      ["drop", 8.5, 2],
      ["failure", 10, null],
    ]);
  });

  it("appends a set with set type and RIR", async () => {
    const token = await userToken("settype-append");
    const session = await createStrength(token, "2026-12-01");
    const entryId = z.string().parse(session.exercises[0]?.id);

    const appended = SetSchema.parse(
      await (
        await send(
          token,
          "POST",
          "/api/session-exercises/" + entryId + "/sets",
          JSON.stringify({ reps: 6, weight_kg: 70, set_type: "rest_pause", rir: 1 }),
        )
      ).json(),
    );

    expect(appended).toMatchObject({ set_type: "rest_pause", rpe: null, rir: 1 });
  });
});

describe("set types and effort", () => {
  it("patches set type, keeps an omitted rating and clears a null one", async () => {
    const token = await userToken("settype-patch");
    const session = await createStrength(token, "2026-12-01");
    const set = z.object({ id: z.string() }).parse(session.exercises[0]?.sets[0]);
    const path = "/api/sets/" + set.id;

    const rated = SetSchema.parse(
      await (
        await send(token, "PATCH", path, JSON.stringify({ set_type: "failure", rpe: 9.5, rir: 1 }))
      ).json(),
    );

    expect(rated).toMatchObject({ set_type: "failure", rpe: 9.5, rir: 1 });

    const kept = SetSchema.parse(
      await (await send(token, "PATCH", path, JSON.stringify({ set_type: "drop" }))).json(),
    );

    expect(kept).toMatchObject({ set_type: "drop", rpe: 9.5, rir: 1 });

    const cleared = SetSchema.parse(
      await (await send(token, "PATCH", path, JSON.stringify({ rpe: null, rir: null }))).json(),
    );

    expect(cleared).toMatchObject({ set_type: "drop", rpe: null, rir: null });
  });

  it("keeps set type, RPE and RIR in history work sets", async () => {
    const token = await userToken("settype-history");

    await send(
      token,
      "POST",
      "/api/sessions",
      sessionBody([{ reps: 8, weight_kg: 60, set_type: "failure", rpe: 10, rir: 0 }]),
    );

    const history = z
      .object({ entries: z.array(z.object({ sets: z.array(SetSchema) })) })
      .parse(await (await send(token, "GET", SQUAT + "/history")).json());

    expect(history.entries[0]?.sets[0]).toMatchObject({
      set_type: "failure",
      rpe: 10,
      rir: 0,
    });
  });
});

describe("set types and effort", () => {
  it("refuses an unknown set type and out-of-range ratings", async () => {
    const token = await userToken("settype-invalid");

    const bodies: readonly SetBody[] = [
      { reps: 8, weight_kg: 60, set_type: "bogus" },
      { reps: 8, weight_kg: 60, rpe: 11 },
      { reps: 8, weight_kg: 60, rpe: 7.25 },
      { reps: 8, weight_kg: 60, rir: -1 },
      { reps: 8, weight_kg: 60, rir: 11 },
      { reps: 8, weight_kg: 60, rir: 2.5 },
    ];

    const refusals: readonly { readonly status: number }[] = await Promise.all(
      bodies.map((body) => refusal(token, "POST", "/api/sessions", sessionBody([body]))),
    );

    expect(refusals.every((result) => result.status === 400)).toBe(true);
  });

  it("enforces the column checks in D1", async () => {
    const token = await userToken("settype-db-check");
    const session = await createStrength(token, "2026-12-01");
    const setId = z.string().parse(session.exercises[0]?.sets[0]?.id);

    await expect(
      env.DB.prepare("UPDATE sets SET set_type = 'bogus' WHERE id = ?1").bind(setId).run(),
    ).rejects.toThrow(/CHECK/u);

    await expect(
      env.DB.prepare("UPDATE sets SET rpe = 11 WHERE id = ?1").bind(setId).run(),
    ).rejects.toThrow(/CHECK/u);

    expect(
      await env.DB.prepare("SELECT set_type, rpe, rir FROM sets WHERE id = ?1").bind(setId).first(),
    ).toEqual({ set_type: "normal", rpe: null, rir: null });
  });
});
