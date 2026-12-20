import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import {
  addTreadmill,
  createWarmUp,
  firstIssue,
  ROWING,
  squatIds,
  squatSession,
  warmUpPlan,
  warmUpSession,
} from "./cardio-flow";
import { PlanSchema } from "./plan-flow";
import { getAt } from "./read-flow";
import {
  ExerciseSchema,
  failure,
  GLOBAL_EXERCISE_ID,
  send,
  SetSchema,
  userToken,
} from "./training-flow";

const VALIDATION = { status: 400, code: "validation" };

// Wednesday 2026-12-02 in Berlin.
const NOW = Date.UTC(2026, 11, 2, 12);

type SetBody = Readonly<Record<string, number>>;

const CARDIO_REFUSALS: readonly (readonly [string, readonly SetBody[], string])[] = [
  ["a cardio set without duration_s", [{ level: 3 }], "duration_s"],
  ["a cardio set with weight", [{ duration_s: 300, weight_kg: 20 }], "weight_kg"],
  ["a cardio set with reps above 1", [{ duration_s: 300, reps: 5 }], "reps"],
];

const STRENGTH_REFUSALS: readonly (readonly [string, SetBody, string])[] = [
  ["with duration_s", { reps: 8, weight_kg: 60, duration_s: 30 }, "duration_s"],
  ["without reps", { weight_kg: 60 }, "reps"],
  ["without weight_kg", { reps: 8 }, "weight_kg"],
];

describe("cardio catalog", () => {
  it("seeds six global cardio exercises without images", async () => {
    const rows = await env.DB.prepare(
      "SELECT id, name_de, image_count FROM exercises WHERE kind = 'cardio' AND user_id IS NULL" +
        " AND image_count = 0 ORDER BY id",
    ).all();

    expect(rows.results).toEqual([
      { id: "elliptical", name_de: "Crosstrainer", image_count: 0 },
      { id: "jump-rope", name_de: "Seilspringen", image_count: 0 },
      { id: "rowing-machine", name_de: "Rudergerät", image_count: 0 },
      { id: "stair-climber", name_de: "Stepper", image_count: 0 },
      { id: "stationary-bike", name_de: "Fahrradergometer", image_count: 0 },
      { id: "treadmill", name_de: "Laufband", image_count: 0 },
    ]);
  });

  it("keeps every foreign key intact after the exercises rebuild", async () => {
    const violations = await env.DB.prepare("PRAGMA foreign_key_check").all();

    expect(violations.results).toEqual([]);
  });

  it("creates a custom cardio exercise", async () => {
    const token = await userToken("cardio-custom");
    const body = JSON.stringify({ name: "Assault Bike", muscle_group: "cardio", kind: "cardio" });
    const response = await send(token, "POST", "/api/exercises", body);

    expect(response.status).toBe(201);
    expect(ExerciseSchema.parse(await response.json()).kind).toBe("cardio");
  });
});

describe("cardio sets in a session", () => {
  it("fills reps 1 and weight_kg 0 and stores the interval", async () => {
    const token = await userToken("cardio-session");
    const session = await createWarmUp(token, [{ duration_s: 300, level: 3 }]);

    expect(session.exercises[0]?.sets[0]).toMatchObject({
      reps: 1,
      weight_kg: 0,
      duration_s: 300,
      distance_m: null,
      level: 3,
    });
    expect(session.exercises[1]?.sets[0]?.duration_s).toBeNull();
  });
});

describe("cardio set refusals", () => {
  it.each(CARDIO_REFUSALS)("refuses %s", async (_name, sets, field) => {
    const token = await userToken("cardio-refuse-" + field);
    const body = warmUpSession("2026-12-01", sets);

    expect(await firstIssue(token, "/api/sessions", body)).toBe("exercises.0.sets.0." + field);
  });

  it.each(STRENGTH_REFUSALS)("refuses a strength set %s", async (_name, set, field) => {
    const token = await userToken("cardio-strength-" + field);

    expect(await firstIssue(token, "/api/sessions", squatSession(set))).toBe(
      "exercises.0.sets.0." + field,
    );
  });

  it("refuses out-of-range interval fields", async () => {
    const token = await userToken("cardio-range");

    const sets: readonly SetBody[] = [
      { duration_s: 0 },
      { duration_s: 36_001 },
      { duration_s: 60, level: 51 },
    ];

    const outcomes = await Promise.all(
      sets.map((set) =>
        failure(token, "POST", "/api/sessions", warmUpSession("2026-12-01", [set])),
      ),
    );

    expect(outcomes).toEqual([VALIDATION, VALIDATION, VALIDATION]);
  });
});

describe("cardio entries and sets", () => {
  it("appends a cardio entry with defaults", async () => {
    const token = await userToken("cardio-entry");
    const session = await createWarmUp(token, []);
    const entry = await addTreadmill(token, session.id);

    expect(entry.sets[0]).toMatchObject({ reps: 1, weight_kg: 0, duration_s: 600 });

    const setPath = "/api/session-exercises/" + entry.id + "/sets";

    expect(await failure(token, "POST", setPath, JSON.stringify({ reps: 1 }))).toEqual(VALIDATION);
  });

  it("appends a cardio set and patches its duration and level", async () => {
    const token = await userToken("cardio-set");
    const session = await createWarmUp(token, []);
    const entry = await addTreadmill(token, session.id);
    const setPath = "/api/session-exercises/" + entry.id + "/sets";
    const appended = await send(token, "POST", setPath, JSON.stringify({ duration_s: 120 }));

    expect(appended.status).toBe(201);

    const set = SetSchema.parse(await appended.json());
    const patch = JSON.stringify({ duration_s: 180, level: 5 });
    const patched = await send(token, "PATCH", "/api/sets/" + set.id, patch);

    expect(SetSchema.parse(await patched.json())).toMatchObject({ duration_s: 180, level: 5 });
  });

  it("refuses duration_s on a strength set patch and a swap across kinds", async () => {
    const token = await userToken("cardio-patch");
    const session = await createWarmUp(token, []);
    const [squatEntry, squatSet] = squatIds(session.exercises);
    const timed = JSON.stringify({ duration_s: 30 });
    const swap = JSON.stringify({ exercise_id: ROWING });

    expect(await failure(token, "PATCH", "/api/sets/" + squatSet, timed)).toEqual(VALIDATION);
    expect(await failure(token, "PATCH", "/api/session-exercises/" + squatEntry, swap)).toEqual({
      status: 409,
      code: "conflict",
    });
  });
});

describe("cardio in plans", () => {
  it("plans a warm-up with reps 1 and no weight target", async () => {
    const token = await userToken("cardio-plan");

    const created = await send(
      token,
      "POST",
      "/api/plans",
      warmUpPlan([{ duration_s: 300, level: 3 }]),
    );

    expect(created.status).toBe(201);

    const plan = PlanSchema.parse(await created.json());

    expect(plan.exercises[0]?.sets[0]).toMatchObject({
      reps: 1,
      weight_kg: null,
      duration_s: 300,
      level: 3,
    });
    expect(plan.exercises[1]?.sets[0]?.duration_s).toBeNull();
  });

  it("refuses a planned warm-up without duration", async () => {
    const token = await userToken("cardio-plan-refuse");

    expect(await firstIssue(token, "/api/plans", warmUpPlan([{ level: 3 }]))).toBe(
      "exercises.0.sets.0.duration_s",
    );
  });
});

describe("cardio stays out of strength read models", () => {
  it("leaves the progression overview", async () => {
    const token = await userToken("cardio-overview");
    await createWarmUp(token, [{ duration_s: 300 }]);

    const response = await getAt(NOW, token, "/api/stats/progression");

    const ids = z
      .object({ exercises: z.array(z.object({ exercise_id: z.string() })) })
      .parse(await response.json())
      .exercises.map((row) => row.exercise_id);

    expect(ids).toEqual([GLOBAL_EXERCISE_ID]);
  });

  it("refuses history, personal best, and progression of a cardio exercise", async () => {
    const token = await userToken("cardio-reads");

    const outcomes = await Promise.all(
      ["history", "personal-best", "progression"].map((read) =>
        failure(token, "GET", "/api/exercises/" + ROWING + "/" + read),
      ),
    );

    expect(outcomes).toEqual([VALIDATION, VALIDATION, VALIDATION]);
  });

  it("counts a session with only a warm-up as one strength session", async () => {
    const token = await userToken("cardio-weeks");

    const body = JSON.stringify({
      type: "strength",
      performed_on: "2026-12-01",
      exercises: [{ exercise_id: ROWING, sets: [{ duration_s: 300 }] }],
    });

    expect((await send(token, "POST", "/api/sessions", body)).status).toBe(201);

    const response = await getAt(NOW, token, "/api/stats/weeks?weeks=1");

    const stats = z
      .object({ weeks: z.array(z.object({ strength_sessions: z.number() })) })
      .parse(await response.json());

    expect(stats.weeks[0]?.strength_sessions).toBe(1);
  });
});
