import { listAuthoredEndurancePlans } from "../db/trainer-endurance";
import { listExercises } from "../db/exercises";
import { templatesOf } from "../db/trainer-templates";
import type { IdentityGate } from "../identity-gate";
import type { Locale } from "../domain/locale";
import { coachPlans } from "./coach-plans";
import { withSummary } from "./endurance-plans";

// The athlete's plan workspace data: strength plans and templates through the coach service,
// endurance drafts authored by this trainer.

export async function planData(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  userId: string,
  owner: string,
  locale: Locale,
) {
  const result = await coachPlans({ db, gate, userId, locale }, owner, {
    kind: "list",
    query: {},
  });

  if (!result.ok) return result;

  const [exercises, saved, endurance] = await Promise.all([
    listExercises(db, "", "active"),
    templatesOf(db, userId),
    listAuthoredEndurancePlans(db, owner, userId, null, null),
  ]);

  const templates = saved.map((template) => template.definition);

  const choices = [];

  for (const item of exercises) {
    if (item.kind === "strength")
      choices.push({ id: item.id, name: item.name, nameDE: item.name_de, measure: item.measure });
  }

  return {
    ok: true,
    plans: "plans" in result.value ? result.value.plans : [],
    choices,
    templates,
    endurance: endurance.map((plan) => withSummary(plan)),
  } as const;
}
