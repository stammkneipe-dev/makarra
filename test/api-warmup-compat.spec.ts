import { describe, expect, it } from "vitest";

import { structured } from "./mcp-flow";
import { PlanSchema } from "./plan-flow";
import { ExportSchema } from "./read-flow";
import { NOW, plansOf, sendAt, TemplateSchema } from "./template-flow";
import { GLOBAL_EXERCISE_ID, send, StrengthSchema, userToken } from "./training-flow";
import { entryIdOf, logSquat, warmupIdOf } from "./warmup-flow";

type SeenExercise = Readonly<{
  exercise_id: string;
  sets: readonly Readonly<{ reps: number; weight_kg: number | null }>[];
}>;

/** What an old app sends back: the work sets it saw, one more rep each, no warmup_sets key. */
function oldAppExercises(exercises: readonly SeenExercise[]): object[] {
  const body: object[] = [];

  for (const exercise of exercises) {
    const sets: object[] = [];

    for (const set of exercise.sets) sets.push({ reps: set.reps + 1, weight_kg: set.weight_kg });

    body.push({ exercise_id: exercise.exercise_id, sets });
  }

  return body;
}

const WARMUPS = [
  { reps: 10, weight_kg: 20 },
  { reps: 5, weight_kg: 30 },
];

/** A template with two squat entries; only the second has warm-ups. */
function rampTemplate(weekdays: readonly number[]): string {
  return JSON.stringify({
    title: "Beine",
    weekdays,
    exercises: [
      { exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 5, weight_kg: 80 }] },
      {
        exercise_id: GLOBAL_EXERCISE_ID,
        warmup_sets: WARMUPS,
        sets: [{ reps: 8, weight_kg: 60 }],
      },
    ],
  });
}

async function createRamp(
  token: string,
  weekdays: readonly number[],
): Promise<ReturnType<typeof TemplateSchema.parse>> {
  const response = await sendAt(NOW, token, "POST", "/api/templates", rampTemplate(weekdays));

  expect(response.status).toBe(201);

  return TemplateSchema.parse(await response.json());
}

describe("old clients against warm-ups", () => {
  it("creates a session without the new key and gets empty warmup_sets", async () => {
    const token = await userToken("compat-session");

    const body = JSON.stringify({
      type: "strength",
      performed_on: "2026-12-01",
      exercises: [{ exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 8, weight_kg: 60 }] }],
    });

    const response = await send(token, "POST", "/api/sessions", body);

    expect(response.status).toBe(201);
    expect(StrengthSchema.parse(await response.json()).exercises[0]?.warmup_sets).toEqual([]);
  });
});

describe("old clients against warm-ups", () => {
  it("keeps stored template warm-ups on an old-shape PATCH, per occurrence", async () => {
    const token = await userToken("compat-template");
    const template = await createRamp(token, []);

    const oldAppBody = JSON.stringify({ exercises: oldAppExercises(template.exercises) });

    const patched = await sendAt(NOW, token, "PATCH", "/api/templates/" + template.id, oldAppBody);
    const kept = TemplateSchema.parse(await patched.json());

    expect(kept.exercises[0]?.warmup_sets).toEqual([]);
    expect(kept.exercises[1]?.warmup_sets).toMatchObject([
      { reps: 10, weight_kg: 20, rest_seconds: 60, warmup: true },
      { reps: 5, weight_kg: 30, rest_seconds: 60, warmup: true },
    ]);
    expect(kept.exercises[1]?.sets).toMatchObject([{ reps: 9, weight_kg: 60, warmup: false }]);
  });
});

describe("old clients against warm-ups", () => {
  it("clears template warm-ups when a new app sends an empty list", async () => {
    const token = await userToken("compat-clear");
    const template = await createRamp(token, []);

    const cleared = JSON.stringify({
      exercises: [
        { exercise_id: GLOBAL_EXERCISE_ID, warmup_sets: [], sets: [{ reps: 8, weight_kg: 60 }] },
      ],
    });

    const response = await sendAt(NOW, token, "PATCH", "/api/templates/" + template.id, cleared);

    expect(TemplateSchema.parse(await response.json()).exercises[0]?.warmup_sets).toEqual([]);
  });
});

describe("old clients against warm-ups", () => {
  it("keeps session warm-ups when an old app patches a set without warmup", async () => {
    const token = await userToken("compat-set");
    const session = await logSquat(token, "2026-12-01", [[10, 20]], [[8, 60]]);
    const warmupId = warmupIdOf(session);

    expect(
      (await send(token, "PATCH", "/api/sets/" + warmupId, JSON.stringify({ weight_kg: 25 })))
        .status,
    ).toBe(200);

    const read = StrengthSchema.parse(
      await (await send(token, "GET", "/api/sessions/" + session.id)).json(),
    );

    expect(read.exercises[0]?.warmup_sets).toMatchObject([{ weight_kg: 25, warmup: true }]);
    expect(read.exercises[0]?.sets).toHaveLength(1);
  });
});

describe("old clients against warm-ups", () => {
  it("appends a work set for an old app that sends no warmup", async () => {
    const token = await userToken("compat-append");
    const session = await logSquat(token, "2026-12-01", [[10, 20]], [[8, 60]]);
    const entryId = entryIdOf(session);

    const response = await send(
      token,
      "POST",
      "/api/session-exercises/" + entryId + "/sets",
      JSON.stringify({ reps: 8, weight_kg: 60 }),
    );

    expect(await response.json()).toMatchObject({ set_number: 3, warmup: false });
  });
});

describe("warm-ups in plans, templates, routines, export", () => {
  it("defaults plan warm-up rest to 60 s and work rest to 120 s", async () => {
    const token = await userToken("warmup-plan");

    const body = JSON.stringify({
      planned_on: "2026-12-03",
      title: "Beine",
      exercises: [
        {
          exercise_id: GLOBAL_EXERCISE_ID,
          warmup_sets: WARMUPS,
          sets: [{ reps: 5, weight_kg: 80 }],
        },
      ],
    });

    const plan = PlanSchema.parse(await (await send(token, "POST", "/api/plans", body)).json());

    expect(plan.exercises[0]?.warmup_sets.map((set) => [set.set_number, set.rest_seconds])).toEqual(
      [
        [1, 60],
        [2, 60],
      ],
    );
    expect(plan.exercises[0]?.sets.map((set) => [set.set_number, set.rest_seconds])).toEqual([
      [3, 120],
    ]);
  });
});

describe("warm-ups in plans, templates, routines, export", () => {
  it("copies warm-ups with 60 s rest into a template made from a session", async () => {
    const token = await userToken("warmup-from-session");
    const session = await logSquat(token, "2026-12-01", [[10, 20]], [[8, 60]]);

    const response = await send(
      token,
      "POST",
      "/api/sessions/" + session.id + "/template",
      JSON.stringify({ title: "Kniebeuge" }),
    );

    const template = TemplateSchema.parse(await response.json());

    expect(template.exercises[0]?.warmup_sets).toMatchObject([
      { reps: 10, weight_kg: 20, rest_seconds: 60 },
    ]);
    expect(template.exercises[0]?.sets).toMatchObject([{ reps: 8, rest_seconds: 120 }]);
  });
});

describe("warm-ups in plans, templates, routines, export", () => {
  it("copies warm-ups unchanged into progressive routine plans", async () => {
    const token = await userToken("warmup-routine");
    await logSquat(token, "2026-11-30", [[1, 150]], [[8, 90]]);
    await createRamp(token, [4]);

    const [plan] = await plansOf(token);

    expect(plan?.exercises[1]?.warmup_sets).toMatchObject([
      { reps: 10, weight_kg: 20 },
      { reps: 5, weight_kg: 30 },
    ]);
    // The heavy warm-up does not raise the routine weight; the work set does.
    expect(plan?.exercises[1]?.sets).toMatchObject([{ reps: 8, weight_kg: 90 }]);
  });
});

describe("warm-ups in plans, templates, routines, export", () => {
  it("keeps template warm-ups in an MCP plan from a template", async () => {
    const token = await userToken("warmup-mcp");
    const template = await createRamp(token, []);

    const plan = PlanSchema.parse(
      await structured(
        token,
        "create_plan",
        JSON.stringify({ planned_on: "2026-12-04", template_id: template.id }),
      ),
    );

    expect(plan.exercises[1]?.warmup_sets).toMatchObject([
      { reps: 10, weight_kg: 20, rest_seconds: 60 },
      { reps: 5, weight_kg: 30, rest_seconds: 60 },
    ]);
  });
});

describe("warm-ups in plans, templates, routines, export", () => {
  it("exports warm-ups apart from work sets", async () => {
    const token = await userToken("warmup-export");
    await logSquat(token, "2026-12-01", [[10, 20]], [[8, 60]]);

    const exported = ExportSchema.parse(await (await send(token, "GET", "/api/export")).json());
    const [session] = exported.sessions;

    expect(session).toMatchObject({ exercises: [{ warmup_sets: [{ warmup: true }] }] });
  });
});
