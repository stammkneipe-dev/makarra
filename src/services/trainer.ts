import { templatesOf } from "../db/trainer-templates";
import { listSessions } from "../db/sessions";
import { listExercises } from "../db/exercises";
import { bodyweightTrendFor } from "./bodyweight";
import { weekStatsFor } from "./stats";
import { coachPlans } from "./coach-plans";
import { ownerAccess } from "../shares";
import type { IdentityGate } from "../identity-gate";
import type { ShareResource } from "../share-types";
import type { Locale } from "../domain/locale";

interface AthleteEntry {
  readonly user_id: string;
  readonly display_name: string;
  readonly resources: readonly ShareResource[];
}

export async function snapshot(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  viewer: string,
  entry: AthleteEntry,
  detail: boolean,
  locale: Locale,
) {
  const owner = entry.user_id;

  const allowed = await Promise.all(
    entry.resources.map((area) => ownerAccess(gate, viewer, owner, area)),
  );

  if (allowed.includes("unavailable")) return "unavailable";

  if (allowed.includes("denied") || viewer === owner) return "gone";
  const training = entry.resources.includes("training");
  const now = Date.now();

  const [sessions, stats, trend] = await Promise.all([
    training ? listSessions(db, owner, { limit: detail ? 30 : 1, include: "swim" }, locale) : [],
    training ? weekStatsFor(db, owner, now, { weeks: detail ? 4 : 1 }) : undefined,
    entry.resources.includes("bodyweight") ? bodyweightTrendFor(db, owner, now, 4) : undefined,
  ]);

  return { entry, sessions, stats, trend };
}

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

  const [exercises, saved] = await Promise.all([
    listExercises(db, "", "active"),
    templatesOf(db, userId),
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
  } as const;
}
