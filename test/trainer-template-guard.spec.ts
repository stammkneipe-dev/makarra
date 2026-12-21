import { z } from "zod";
import { env } from "cloudflare:workers";
import { expect, it } from "vitest";
import { sweepExpiredAuthRows } from "../src/db/auth-hygiene";
import {
  importTemplate,
  issueTemplateLink,
  saveTemplate,
  templateLinks,
} from "../src/db/trainer-templates";
import { trainerTemplate } from "../src/trainer-template-schemas";
import { programCopy, validRotation } from "../src/services/trainer-templates";
import { rowCount } from "./auth-flow";
import { shareUser } from "./share-flow";

const target = {
  exercise_id: "barbell-squat",
  sets: 3,
  reps: 5,
  rest_seconds: 100,
  suggested_weight_kg: null,
};

const definition = trainerTemplate.parse({
  title: "Kraft",
  description: null,
  weeks: 8,
  sessions_per_week: 2,
  workouts: [{ title: "A", exercises: [target] }],
});

it("requires the same target for a repeated exercise in the rotation", () => {
  const workouts = [...definition.workouts, { title: "B", exercises: [{ ...target, reps: 7 }] }];
  const catalog = [{ id: target.exercise_id, name: "Kniebeuge" }];

  expect(validRotation({ ...definition, workouts }, catalog)).toBe(false);
  expect(
    validRotation(
      { ...definition, workouts: [...definition.workouts, ...definition.workouts] },
      catalog,
    ),
  ).toBe(true);
});

it("checks expiry inside the copy transaction and removes stale snapshots on the daily sweep", async () => {
  const trainer = await shareUser("stale-template");
  const athlete = await shareUser("stale-recipient");
  const db = env.DB;
  const id = z.uuid().parse(await saveTemplate(db, trainer.userId, definition));
  const past = "2000-01-01T00:00:00.000Z";
  const future = "2099-01-01T00:00:00.000Z";

  await issueTemplateLink(db, trainer.userId, id, "expired", past);
  await issueTemplateLink(db, trainer.userId, id, "current", future);

  const imported = await importTemplate(db, "expired", programCopy(definition, athlete.userId));

  expect(imported).toBe(false);
  expect(
    await rowCount("SELECT count(*) AS n FROM programs WHERE user_id=?1", athlete.userId),
  ).toBe(0);
  const links = "SELECT count(*) AS n FROM trainer_template_links WHERE template_id=?1";
  expect(await rowCount(links, id)).toBe(2);

  await sweepExpiredAuthRows(db, { nowIso: new Date().toISOString(), keyStaleBeforeIso: past });
  expect(await rowCount(links, id)).toBe(1);
  expect(await templateLinks(db, trainer.userId, id)).toHaveLength(1);
});
