import { describe, expect, it } from "vitest";
import { z } from "zod";

import { ROWING } from "./cardio-flow";
import { getAt, WeeksSchema } from "./read-flow";
import { GLOBAL_EXERCISE_ID, send, SetSchema, StrengthSchema, userToken } from "./training-flow";
import { BestSchema, entryIdOf, logSquat, NOW, refusal, SuggestionSchema } from "./warmup-flow";

const SQUAT = "/api/exercises/" + GLOBAL_EXERCISE_ID;

const HistorySchema = z.object({
  entries: z.array(z.object({ warmup_sets: z.array(SetSchema), sets: z.array(SetSchema) })),
});

describe("warm-up sets in sessions", () => {
  it("stores warm-ups first in warmup_sets and work sets after them in sets", async () => {
    const token = await userToken("warmup-split");

    const session = await logSquat(
      token,
      "2026-12-01",
      [
        [10, 20],
        [5, 40],
      ],
      [
        [8, 60],
        [8, 60],
        [8, 60],
      ],
    );

    const entry = session.exercises[0];

    expect(entry?.warmup_sets.map((set) => [set.set_number, set.warmup])).toEqual([
      [1, true],
      [2, true],
    ]);
    expect(entry?.sets.map((set) => [set.set_number, set.warmup])).toEqual([
      [3, false],
      [4, false],
      [5, false],
    ]);
  });
});

describe("warm-up sets in sessions", () => {
  it("keeps a heavy warm-up out of the personal best and history work sets", async () => {
    const token = await userToken("warmup-best");
    await logSquat(token, "2026-12-01", [[1, 200]], [[5, 60]]);

    const best = BestSchema.parse(
      await (await send(token, "GET", SQUAT + "/personal-best")).json(),
    );

    const history = HistorySchema.parse(
      await (await send(token, "GET", SQUAT + "/history")).json(),
    );

    expect(best.best_weight?.weight_kg).toBe(60);
    expect(history.entries[0]?.warmup_sets.map((set) => set.weight_kg)).toEqual([200]);
    expect(history.entries[0]?.sets.map((set) => set.weight_kg)).toEqual([60]);
  });
});

describe("warm-up sets in sessions", () => {
  it("suggests from work sets only and numbers its targets from 1", async () => {
    const token = await userToken("warmup-progression");

    const work: [number, number][] = [
      [12, 60],
      [12, 60],
      [12, 60],
    ];

    await logSquat(token, "2026-11-30", [[10, 20]], work);

    const next = SuggestionSchema.parse(
      await (await send(token, "GET", SQUAT + "/progression")).json(),
    );

    expect(next.suggestion).toMatchObject({ kind: "add_weight", weight_kg: 62.5, sets: 3 });

    await logSquat(
      token,
      "2026-12-01",
      [
        [10, 20],
        [5, 30],
      ],
      [
        [10, 60],
        [9, 60],
      ],
    );

    const reps = SuggestionSchema.parse(
      await (await send(token, "GET", SQUAT + "/progression")).json(),
    );

    expect(reps.suggestion.targets).toEqual([
      { set_number: 1, reps: 11 },
      { set_number: 2, reps: 10 },
    ]);
  });
});

describe("warm-up sets in sessions", () => {
  it("reads the previous session when the latest has only warm-ups of the exercise", async () => {
    const token = await userToken("warmup-only-latest");
    await logSquat(token, "2026-11-30", [], [[12, 60]]);
    await logSquat(token, "2026-12-01", [[10, 20]], []);

    const next = SuggestionSchema.parse(
      await (await send(token, "GET", SQUAT + "/progression")).json(),
    );

    expect(next.suggestion).toMatchObject({ kind: "add_weight", weight_kg: 62.5 });
  });
});

describe("warm-up sets in sessions", () => {
  it("leaves warm-ups out of the progression overview", async () => {
    const token = await userToken("warmup-overview");
    await logSquat(token, "2026-12-01", [[1, 150]], [[8, 60]]);

    const response = await getAt(NOW, token, "/api/stats/progression");

    const overview = z
      .object({ exercises: z.array(z.object({ last_best: z.object({ weight_kg: z.number() }) })) })
      .parse(await response.json());

    expect(overview.exercises[0]?.last_best.weight_kg).toBe(60);
  });
});

describe("warm-up sets in sessions", () => {
  it("does not count a warm-up-only session toward the week, but empty and cardio ones", async () => {
    const token = await userToken("warmup-weeks");
    await logSquat(token, "2026-12-01", [[10, 20]], []);

    const weeks = async (): Promise<number | undefined> =>
      WeeksSchema.parse(await (await getAt(NOW, token, "/api/stats/weeks?weeks=1")).json()).weeks[0]
        ?.strength_sessions;

    expect(await weeks()).toBe(0);

    const empty = JSON.stringify({ type: "strength", performed_on: "2026-12-01", exercises: [] });

    const rowing = JSON.stringify({
      type: "strength",
      performed_on: "2026-12-02",
      exercises: [{ exercise_id: ROWING, sets: [{ duration_s: 300 }] }],
    });

    expect((await send(token, "POST", "/api/sessions", empty)).status).toBe(201);
    expect((await send(token, "POST", "/api/sessions", rowing)).status).toBe(201);
    expect(await weeks()).toBe(2);
  });
});

describe("warm-up sets in sessions", () => {
  it("refuses warm-ups on cardio, in a session and on an appended set", async () => {
    const token = await userToken("warmup-cardio");

    const body = JSON.stringify({
      type: "strength",
      performed_on: "2026-12-01",
      exercises: [{ exercise_id: ROWING, warmup_sets: [{ duration_s: 60 }], sets: [] }],
    });

    expect(await refusal(token, "POST", "/api/sessions", body)).toEqual({
      status: 400,
      path: "exercises.0.warmup_sets",
    });

    const rowing = JSON.stringify({
      type: "strength",
      performed_on: "2026-12-01",
      exercises: [{ exercise_id: ROWING, sets: [{ duration_s: 300 }] }],
    });

    const session = StrengthSchema.parse(
      await (await send(token, "POST", "/api/sessions", rowing)).json(),
    );

    const entryId = entryIdOf(session);
    const append = JSON.stringify({ duration_s: 60, warmup: true });

    expect(
      await refusal(token, "POST", "/api/session-exercises/" + entryId + "/sets", append),
    ).toEqual({ status: 400, path: "warmup" });
  });
});

describe("warm-up sets in sessions", () => {
  it("appends a warm-up, switches its role, and keeps the role on a plain patch", async () => {
    const token = await userToken("warmup-roles");
    const session = await logSquat(token, "2026-12-01", [], [[8, 60]]);
    const entryId = entryIdOf(session);

    const appended = SetSchema.parse(
      await (
        await send(
          token,
          "POST",
          "/api/session-exercises/" + entryId + "/sets",
          JSON.stringify({ reps: 10, weight_kg: 20, warmup: true }),
        )
      ).json(),
    );

    expect(appended).toMatchObject({ set_number: 2, warmup: true });

    const kept = SetSchema.parse(
      await (
        await send(token, "PATCH", "/api/sets/" + appended.id, JSON.stringify({ reps: 6 }))
      ).json(),
    );

    expect(kept).toMatchObject({ reps: 6, warmup: true });

    const switched = SetSchema.parse(
      await (
        await send(token, "PATCH", "/api/sets/" + appended.id, JSON.stringify({ warmup: false }))
      ).json(),
    );

    expect(switched.warmup).toBe(false);

    const read = StrengthSchema.parse(
      await (await send(token, "GET", "/api/sessions/" + session.id)).json(),
    );

    expect(read.exercises[0]?.warmup_sets).toEqual([]);
    expect(read.exercises[0]?.sets).toHaveLength(2);
  });
});

describe("warm-up sets in sessions", () => {
  it("refuses a warmup key inside an array set", async () => {
    const token = await userToken("warmup-array-key");

    const body = JSON.stringify({
      type: "strength",
      performed_on: "2026-12-01",
      exercises: [
        { exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 8, weight_kg: 60, warmup: true }] },
      ],
    });

    expect((await send(token, "POST", "/api/sessions", body)).status).toBe(400);
  });
});
