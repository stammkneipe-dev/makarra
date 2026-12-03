import { describe, expect, it } from "vitest";

import { PlanSchema } from "./plan-flow";
import {
  entryAt,
  firstSetId,
  logPair,
  numbersOf,
  PAIR,
  planJson,
  templateJson,
} from "./superset-flow";
import { NOW, sendAt, TemplateSchema } from "./template-flow";
import { send, StrengthSchema, userToken } from "./training-flow";

type Seen = Readonly<{ exercise_id: string; sets: readonly Readonly<{ reps: number }>[] }>;

/** What an old app sends back: exercise ids and work sets, no superset or warmup_sets key. */
function oldAppExercises(exercises: readonly Seen[]): object[] {
  return exercises.map((exercise) => ({
    exercise_id: exercise.exercise_id,
    sets: exercise.sets.map((set) => ({ reps: set.reps + 1 })),
  }));
}

/** What a new app sends to clear: both keys, empty. */
function clearedExercises(exercises: readonly Seen[]): object[] {
  return exercises.map((exercise) => ({
    exercise_id: exercise.exercise_id,
    superset: null,
    warmup_sets: [],
    sets: exercise.sets.map((set) => ({ reps: set.reps })),
  }));
}

async function pairTemplate(token: string): Promise<ReturnType<typeof TemplateSchema.parse>> {
  const created = await sendAt(NOW, token, "POST", "/api/templates", templateJson(PAIR));

  return TemplateSchema.parse(await created.json());
}

async function patchTemplate(token: string, id: string, exercises: readonly object[]) {
  const body = JSON.stringify({ exercises });
  const patched = await sendAt(NOW, token, "PATCH", "/api/templates/" + id, body);

  return numbersOf(TemplateSchema.parse(await patched.json()).exercises);
}

describe("old clients against supersets: templates", () => {
  it("keeps stored template groups on an old-shape PATCH", async () => {
    const token = await userToken("ssc-template");
    const template = await pairTemplate(token);

    expect(await patchTemplate(token, template.id, oldAppExercises(template.exercises))).toEqual([
      1,
      1,
      null,
    ]);
  });

  it("clears template groups when a new app sends null", async () => {
    const token = await userToken("ssc-clear");
    const template = await pairTemplate(token);

    expect(await patchTemplate(token, template.id, clearedExercises(template.exercises))).toEqual([
      null,
      null,
      null,
    ]);
  });
});

describe("old clients against supersets: plans", () => {
  it("keeps plan groups on an old-shape plan PATCH", async () => {
    const token = await userToken("ssc-plan");
    const created = await sendAt(NOW, token, "POST", "/api/plans", planJson(PAIR));
    const plan = PlanSchema.parse(await created.json());
    const patched = await sendAt(NOW, token, "PATCH", "/api/plans/" + plan.id, '{"title":"Neu"}');

    expect(numbersOf(PlanSchema.parse(await patched.json()).exercises)).toEqual([1, 1, null]);
  });
});

describe("old clients against supersets: sessions", () => {
  it("keeps session groups on old-shape session, entry, and set writes", async () => {
    const token = await userToken("ssc-session");
    const session = await logPair(token);
    const entry = "/api/session-exercises/" + entryAt(session, 0);

    await send(token, "PATCH", "/api/sessions/" + session.id, '{"notes":"gut"}');
    await send(token, "PATCH", entry, '{"notes":"eng"}');
    await send(token, "PATCH", "/api/sets/" + firstSetId(session), '{"reps":6}');
    await send(token, "POST", entry + "/sets", '{"reps":8,"weight_kg":60}');

    const read = await send(token, "GET", "/api/sessions/" + session.id);

    expect(numbersOf(StrengthSchema.parse(await read.json()).exercises)).toEqual([1, 1, null]);
  });

  it("creates a session without the key and gets superset null", async () => {
    const token = await userToken("ssc-create");
    const exercises = [{ exercise_id: "barbell-squat", sets: [{ reps: 5, weight_kg: 60 }] }];
    const body = JSON.stringify({ type: "strength", performed_on: "2026-12-01", exercises });
    const response = await send(token, "POST", "/api/sessions", body);

    expect(numbersOf(StrengthSchema.parse(await response.json()).exercises)).toEqual([null]);
  });
});
