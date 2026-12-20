import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

import { statusOf } from "./own-exercise-flow";
import {
  IdRowsSchema,
  PLANK,
  plankIds,
  plankProgram,
  plankSession,
  refusal,
  sessionBody,
} from "./time-flow";
import { send, SetSchema, userToken } from "./training-flow";

const TIME_IDS = [
  "crucifix",
  "isometric-chest-squeezes",
  "isometric-neck-exercise-front-and-back",
  "isometric-neck-exercise-sides",
  "plank",
  "plate-pinch",
  "side-bridge",
];

describe("time sets migration", () => {
  it("sets measure time on the catalog holds only", async () => {
    const rows = await env.DB.prepare(
      // The stretches of 0043 hold for time too; test/catalog-stretching.spec.ts covers them.
      "SELECT id FROM exercises WHERE measure = 'time' AND user_id IS NULL" +
        " AND created_at < '2026-12-19' ORDER BY id",
    ).all();

    expect(IdRowsSchema.parse(rows.results).map((row) => row.id)).toEqual(TIME_IDS);

    const other = await env.DB.prepare(
      "SELECT count(*) AS n FROM exercises WHERE measure = 'time' AND kind != 'strength'",
    ).first();

    expect(other).toEqual({ n: 0 });
  });

  it("gives the built-in programs' plank a 30 s target", async () => {
    const rows = await env.DB.prepare(
      // Home programs (0042) hold longer as they get harder; they never had a reps plank.
      "SELECT DISTINCT reps, duration_s FROM program_exercises WHERE exercise_id = 'plank'" +
        " AND workout_id NOT LIKE 'zuhause-%'",
    ).all();

    expect(rows.results).toEqual([{ reps: 1, duration_s: 30 }]);
  });

  it("keeps every foreign key intact", async () => {
    expect((await env.DB.prepare("PRAGMA foreign_key_check").all()).results).toEqual([]);
  });
});

describe("time sets in a session", () => {
  it("stores duration_s with reps 1 and an optional weight", async () => {
    const token = await userToken("time-session");

    const session = await plankSession(token, "2026-12-01", [
      { duration_s: 45 },
      { duration_s: 30, weight_kg: 10 },
    ]);

    expect(session.exercises[0]?.exercise_measure).toBe("time");

    expect(session.exercises[0]?.sets).toMatchObject([
      { reps: 1, weight_kg: 0, duration_s: 45, distance_m: null, level: null },
      { reps: 1, weight_kg: 10, duration_s: 30 },
    ]);
  });

  it("reads an old app's reps as seconds held", async () => {
    const token = await userToken("time-old-app");
    const session = await plankSession(token, "2026-12-01", [{ reps: 30, weight_kg: 0 }]);

    expect(session.exercises[0]?.sets[0]).toMatchObject({ reps: 1, duration_s: 30 });
  });

  it("refuses level, and reps above 1 next to a time", async () => {
    const token = await userToken("time-refuse");
    const level = sessionBody([{ duration_s: 30, level: 3 }]);
    const reps = sessionBody([{ duration_s: 30, reps: 5 }]);

    expect(await refusal(token, "POST", "/api/sessions", level)).toEqual({
      status: 400,
      path: "exercises.0.sets.0.level",
    });

    expect(await refusal(token, "POST", "/api/sessions", reps)).toEqual({
      status: 400,
      path: "exercises.0.sets.0.reps",
    });
  });
});

describe("time sets one by one", () => {
  it("appends a warm-up hold and patches the time", async () => {
    const token = await userToken("time-patch");
    const session = await plankSession(token, "2026-12-01", [{ duration_s: 30 }]);
    const [entryId, setId] = plankIds(session);
    const warmupBody = JSON.stringify({ duration_s: 15, warmup: true });

    const warmup = await send(
      token,
      "POST",
      "/api/session-exercises/" + entryId + "/sets",
      warmupBody,
    );

    expect(SetSchema.parse(await warmup.json())).toMatchObject({ warmup: true, duration_s: 15 });

    const patched = await send(token, "PATCH", "/api/sets/" + setId, '{"duration_s":52}');

    expect(SetSchema.parse(await patched.json())).toMatchObject({ reps: 1, duration_s: 52 });
  });

  it("keeps the hold when an old app sends its unchanged reps 1", async () => {
    const token = await userToken("time-patch-old");
    const session = await plankSession(token, "2026-12-01", [{ duration_s: 52 }]);
    const [, setId] = plankIds(session);
    const old = await send(token, "PATCH", "/api/sets/" + setId, '{"reps":1,"weight_kg":5}');

    expect(SetSchema.parse(await old.json())).toMatchObject({ duration_s: 52, weight_kg: 5 });
  });
});

describe("time sets in plans, templates, and programs", () => {
  const exercises = [{ exercise_id: PLANK, sets: [{ duration_s: 40, rest_seconds: 60 }] }];

  it("carries the target seconds in a plan", async () => {
    const token = await userToken("time-plan");
    const body = JSON.stringify({ planned_on: "2026-12-03", title: "Core", exercises });
    const plan = await send(token, "POST", "/api/plans", body);

    expect(plan.status).toBe(201);

    expect(await plan.json()).toMatchObject({
      exercises: [{ sets: [{ reps: 1, weight_kg: null, duration_s: 40, rest_seconds: 60 }] }],
    });
  });

  it("carries the target seconds in a template", async () => {
    const token = await userToken("time-template");
    const body = JSON.stringify({ title: "Core", exercises });
    const template = await send(token, "POST", "/api/templates", body);

    expect(template.status).toBe(201);

    expect(await template.json()).toMatchObject({
      exercises: [{ sets: [{ reps: 1, duration_s: 40 }] }],
    });
  });

  it("takes a time target in a custom program and refuses a weight rule on it", async () => {
    const token = await userToken("time-program");
    const none = await send(token, "POST", "/api/programs", plankProgram({ kind: "none" }));
    const linear = { kind: "linear", increment_kg: 2.5, deload_after: 3, deload_percent: 10 };

    expect(none.status).toBe(201);

    expect(await refusal(token, "POST", "/api/programs", plankProgram(linear))).toEqual({
      status: 400,
      path: "workouts.0.exercises.0.progression",
    });
  });

  it("refuses an exercise swap from a time exercise to a rep one", async () => {
    const token = await userToken("time-swap");
    const session = await plankSession(token, "2026-12-01", [{ duration_s: 30 }]);
    const [entryId] = plankIds(session);
    const path = "/api/session-exercises/" + entryId;

    expect(await statusOf(token, ["PATCH", path, { exercise_id: "barbell-squat" }])).toBe(409);
  });
});

describe("time sets from an old app", () => {
  it("reads a plank of 1 rep, as old starters plan it, as 30 s", async () => {
    const token = await userToken("time-old-starter");

    const body = JSON.stringify({
      title: "A",
      exercises: [{ exercise_id: PLANK, sets: [{ reps: 1 }] }],
    });

    const template = await send(token, "POST", "/api/templates", body);

    expect(template.status).toBe(201);

    expect(await template.json()).toMatchObject({
      exercises: [{ sets: [{ reps: 1, duration_s: 30 }] }],
    });

    const session = await plankSession(token, "2026-12-01", [{ reps: 1, weight_kg: 0 }]);

    expect(session.exercises[0]?.sets[0]).toMatchObject({ reps: 1, duration_s: 30 });
  });
});
