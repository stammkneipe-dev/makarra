import { expect, it } from "vitest";
import { z } from "zod";

import { createPlan } from "./plan-flow";
import { createExercise, send } from "./training-flow";
import {
  athletePlan,
  bench,
  browser,
  createFromEditor,
  EditorError,
  form,
  linked,
  planDay,
  planDefinition,
  squat,
} from "./trainer-plan-editor-flow";

it("refuses a stale revision and keeps the stored plan", async () => {
  const { trainer, athlete, detail } = await linked("editor-stale");

  const created = await createFromEditor(trainer.cookie, detail, JSON.stringify(planDefinition()));

  const moved = await form(
    trainer.cookie,
    detail + "/plans/" + created.id,
    { title: "Zwischenstand", planned_on: planDay(3) },
    false,
  );

  expect(moved.status).toBe(303);

  const definition = JSON.stringify({
    title: "Stale",
    planned_on: planDay(4),
    exercises: [{ exercise_id: squat, sets: [{ reps: 1, weight_kg: 1 }] }],
    expected_updated_at: created.updated_at,
  });

  const stale = await form(trainer.cookie, detail + "/plans/" + created.id, { definition });

  expect(stale.status).toBe(409);

  const error = EditorError.parse(await stale.json());

  expect(error.error.details).toMatchObject({ reason: "stale" });
  expect(error.submitted.definition).toBe(definition);

  const unchanged = await athletePlan(athlete.token, created.id);

  expect(unchanged.title).toBe("Zwischenstand");
  expect(unchanged.exercises.map((item) => item.exercise_id)).toEqual([squat, bench]);
});

it("refuses a started plan for the editor and the legacy form", async () => {
  const { trainer, athlete, detail } = await linked("editor-started");

  const created = await createFromEditor(trainer.cookie, detail, JSON.stringify(planDefinition()));

  const started = await send(athlete.token, "POST", "/api/plans/" + created.id + "/start", "{}");

  expect(started.status).toBe(200);

  const running = await athletePlan(athlete.token, created.id);

  const edit = await form(trainer.cookie, detail + "/plans/" + created.id, {
    definition: JSON.stringify({
      title: "Started",
      planned_on: planDay(4),
      exercises: [{ exercise_id: squat, sets: [{ reps: 1, weight_kg: 1 }] }],
      expected_updated_at: running.updated_at,
    }),
  });

  expect(edit.status).toBe(409);
  expect(EditorError.parse(await edit.json()).error.details).toMatchObject({ reason: "started" });

  const legacy = await form(
    trainer.cookie,
    detail + "/plans/" + created.id,
    { title: "Legacy" },
    false,
  );

  expect(legacy.status).toBe(404);

  const locked = await athletePlan(athlete.token, created.id);

  expect(locked.title).toBe("Push A");
  expect(locked.started_at).not.toBeNull();
});

it("refuses without the plans grant and after revocation", async () => {
  const unshared = await linked("editor-grant", ["training"]);

  const denied = await form(unshared.trainer.cookie, unshared.detail + "/plans", {
    definition: JSON.stringify(planDefinition()),
  });

  expect(denied.status).toBe(404);

  const { trainer, athlete, detail } = await linked("editor-revoke");

  const authored = await createFromEditor(trainer.cookie, detail, JSON.stringify(planDefinition()));

  const revokedShare = await browser(athlete.cookie, "/trainer/outgoing/" + trainer.userId, "POST");

  expect(revokedShare.status).toBe(303);

  const revoked = await form(trainer.cookie, detail + "/plans/" + authored.id, {
    definition: JSON.stringify({ ...planDefinition(), title: "Revoked" }),
  });

  expect(revoked.status).toBe(404);
  expect((await athletePlan(athlete.token, authored.id)).title).toBe("Push A");
});

it("refuses another author and the athlete herself", async () => {
  const { trainer, athlete, detail } = await linked("editor-owner");

  const authored = await createFromEditor(trainer.cookie, detail, JSON.stringify(planDefinition()));

  const own = await createPlan(athlete.token, planDay(-7));

  const foreign = await form(trainer.cookie, detail + "/plans/" + own.id, {
    definition: JSON.stringify({ ...planDefinition(), title: "Fremd" }),
  });

  expect(foreign.status).toBe(404);

  const self = await form(athlete.cookie, "/trainer/" + athlete.userId + "/plans/" + authored.id, {
    definition: JSON.stringify({ ...planDefinition(), title: "Selbst" }),
  });

  expect(self.status).toBe(404);
  expect((await athletePlan(athlete.token, authored.id)).title).toBe("Push A");
});

it("echoes inputs on validation failures", async () => {
  const { trainer, detail } = await linked("editor-invalid");

  const broken = "{not json";

  const invalid = await form(trainer.cookie, detail + "/plans", { definition: broken });

  expect(invalid.status).toBe(400);

  const error = EditorError.parse(await invalid.json());

  expect(error.error.code).toBe("validation");
  expect(error.error.details).toHaveProperty("issues");
  expect(error.submitted.definition).toBe(broken);

  const incomplete = JSON.stringify({ title: "Ohne Übungen", planned_on: planDay(0) });

  const missing = await form(trainer.cookie, detail + "/plans", { definition: incomplete });

  expect(missing.status).toBe(400);
  expect(EditorError.parse(await missing.json()).submitted.definition).toBe(incomplete);
});

it("never exposes a private exercise", async () => {
  const { trainer, athlete, detail } = await linked("editor-private");

  const privateExercise = await createExercise(athlete.token);

  const definition = JSON.stringify({
    ...planDefinition(),
    exercises: [{ exercise_id: privateExercise.id, sets: [{ reps: 5 }] }],
  });

  const response = await form(trainer.cookie, detail + "/plans", { definition });
  const text = await response.text();

  expect(response.status).toBe(404);
  expect(text).not.toContain("Eigenes Kabelrudern");
  expect(EditorError.parse(JSON.parse(text)).submitted.definition).toBe(definition);

  const list = await send(trainer.token, "GET", "/api/users/" + athlete.userId + "/plans");

  expect(list.status).toBe(200);

  const plans = z.object({ plans: z.array(z.object({ id: z.string() })) }).parse(await list.json());

  expect(plans.plans).toHaveLength(0);
});
