import { expect, it } from "vitest";
import { z } from "zod";

import { send } from "./training-flow";
import {
  athletePlan,
  bench,
  createFromEditor,
  EditorReply,
  form,
  linked,
  planDay,
  planDefinition,
  squat,
} from "./trainer-plan-editor-flow";

it("creates a plan from the editor definition with two exercises", async () => {
  const { trainer, athlete, detail } = await linked("editor-write");

  const created = await createFromEditor(trainer.cookie, detail, JSON.stringify(planDefinition()));

  expect(created.exercises.map((item) => item.position)).toEqual([1, 2]);
  expect(created.exercises[0]?.exercise_id).toBe(squat);
  expect(created.exercises[0]?.sets).toMatchObject([
    { set_number: 1, reps: 8, weight_kg: 60 },
    { set_number: 2, reps: 8, weight_kg: 62.5 },
    { set_number: 3, reps: 10, rest_seconds: 180 },
  ]);
  expect(created.exercises[1]?.exercise_id).toBe(bench);
  expect(created.exercises[1]?.sets).toMatchObject([
    { reps: 5, weight_kg: 80, rest_seconds: 120 },
    { reps: 5, weight_kg: 82.5 },
  ]);

  const stored = await athletePlan(athlete.token, created.id);

  expect(stored.exercises.map((item) => item.exercise_id)).toEqual([squat, bench]);
});

it("replaces the exercises on edit", async () => {
  const { trainer, athlete, detail } = await linked("editor-edit");

  const created = await createFromEditor(trainer.cookie, detail, JSON.stringify(planDefinition()));

  const submitted = JSON.stringify({
    title: "Push A neu",
    planned_on: planDay(1),
    notes: null,
    expected_updated_at: created.updated_at,
    exercises: [
      { exercise_id: bench, sets: [{ reps: 3, weight_kg: 85 }] },
      {
        exercise_id: squat,
        sets: [
          { reps: 12, weight_kg: 50 },
          { reps: 12, weight_kg: 52.5 },
        ],
      },
    ],
  });

  const edited = await form(trainer.cookie, detail + "/plans/" + created.id, {
    definition: submitted,
  });

  expect(edited.status).toBe(200);

  const reply = EditorReply.parse(await edited.json());

  expect(reply.plan.updated_at).not.toBe(created.updated_at);
  expect(reply.plan).toMatchObject({ title: "Push A neu", planned_on: planDay(1), notes: null });
  expect(reply.plan.exercises.map((item) => item.exercise_id)).toEqual([bench, squat]);
  expect(reply.plan.exercises[0]?.sets).toHaveLength(1);

  const replaced = await athletePlan(athlete.token, created.id);

  expect(replaced.exercises.map((item) => item.exercise_id)).toEqual([bench, squat]);
  expect(replaced.exercises.flatMap((item) => item.sets).map((set) => set.reps)).toEqual([
    3, 12, 12,
  ]);
  expect(replaced.exercises[1]?.sets).toMatchObject([
    { reps: 12, weight_kg: 50 },
    { reps: 12, weight_kg: 52.5 },
  ]);
});

it("keeps the legacy create and edit forms", async () => {
  const { trainer, athlete, detail } = await linked("editor-legacy");

  const created = await form(
    trainer.cookie,
    detail + "/plans",
    {
      title: "Beine",
      planned_on: planDay(0),
      exercise_id: squat,
      reps: "8",
      weight: "50",
      sets: "3",
    },
    false,
  );

  expect(created.status).toBe(303);

  const root = "/api/users/" + athlete.userId + "/plans";
  const list = await send(trainer.token, "GET", root);

  const plans = z
    .object({ plans: z.array(z.object({ id: z.string() })).min(1) })
    .parse(await list.json()).plans;

  const item = z.object({ id: z.string() }).parse(plans[0]);

  const edited = await form(
    trainer.cookie,
    detail + "/plans/" + item.id,
    { title: "Legacy", planned_on: planDay(1) },
    false,
  );

  expect(edited.status).toBe(303);
  expect((await athletePlan(athlete.token, item.id)).title).toBe("Legacy");
});
