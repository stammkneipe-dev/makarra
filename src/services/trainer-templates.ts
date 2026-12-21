import { mintShareCode, sha256Hex } from "../auth";
import {
  importTemplate,
  issueTemplateLink,
  templateOffer,
  trainerCatalog,
} from "../db/trainer-templates";
import type { NewProgram } from "../db/programs";
import type { NewProgramExercise } from "../domain/programs";
import { INVITATION_TTL_MS, SHARE_ACCEPT_PATH } from "../shares";
import type { CatalogItem, Target, TrainerTemplate } from "../trainer-template-schemas";

/** Runs track one target per exercise across the rotation. Never silently change the preview. */
export function validRotation(definition: TrainerTemplate, catalog: readonly CatalogItem[]) {
  const available = new Set(catalog.map((item) => item.id));
  const targets = new Map<string, Target>();

  for (const workout of definition.workouts) {
    const seen = new Set<string>();

    for (const target of workout.exercises) {
      const id = target.exercise_id;
      const previous = targets.get(id);

      if (!available.has(id) || seen.has(id)) return false;

      if (
        previous &&
        (previous.reps !== target.reps ||
          previous.sets !== target.sets ||
          previous.rest_seconds !== target.rest_seconds ||
          previous.suggested_weight_kg !== target.suggested_weight_kg)
      )
        return false;

      targets.set(id, target);
      seen.add(id);
    }
  }

  return definition.weeks * definition.sessions_per_week >= definition.workouts.length;
}

export async function shareTemplate(
  db: Readonly<D1Database>,
  owner: string,
  template: string,
  origin: string,
) {
  const code = mintShareCode();
  const expires = new Date(Date.now() + INVITATION_TTL_MS).toISOString();
  const id = await issueTemplateLink(db, owner, template, await sha256Hex(code), expires);

  if (id === null) return null;
  const url = new URL(SHARE_ACCEPT_PATH, origin);
  url.searchParams.set("code", code);

  return { id, url: url.href };
}

export async function previewTemplate(db: Readonly<D1Database>, code: string, recipient: string) {
  const offer = await templateOffer(db, await sha256Hex(code), recipient);

  if (!offer) return null;
  const catalog = await trainerCatalog(db);

  if (!validRotation(offer.snapshot, catalog)) return null;

  return { offer, catalog };
}

function programTarget(target: Target): NewProgramExercise {
  return {
    ...target,
    duration_s: null,
    distance_m: null,
    level: null,
    main: false,
    progression: { kind: "none" },
    warmup_sets: [],
    notes: null,
    superset: null,
  };
}

export async function acceptTemplate(db: Readonly<D1Database>, code: string, recipient: string) {
  const preview = await previewTemplate(db, code, recipient);

  if (!preview) return null;
  const definition = preview.offer.snapshot;

  const copy = programCopy(definition, recipient);
  const copied = await importTemplate(db, await sha256Hex(code), copy);

  return copied ? definition.title : null;
}

export function programCopy(definition: TrainerTemplate, recipient: string): NewProgram {
  return {
    ...definition,
    id: crypto.randomUUID(),
    userId: recipient,
    clientRequestId: null,
    nowIso: new Date().toISOString(),
    equipment: "gym",
    experience: "beginner",
    deload_week: null,
    deload_load_percent: 70,
    workouts: definition.workouts.map((workout) => ({
      title: workout.title,
      exercises: workout.exercises.map(programTarget),
    })),
  };
}
