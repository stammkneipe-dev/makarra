// What each exercise needs from the detailed equipment list (ADR-038). Rules read the catalog name
// and the coarse equipment; EXERCISE_NEEDS_OVERRIDES fixes what the rules get wrong. The review
// list is docs/design/exercise-equipment-review.md (scripts/exercise-needs-review.mjs).

import type { ExerciseEquipment } from "../exercise-types";
import type { EquipmentNeeds } from "./equipment";
import { fallbackNeeds } from "./equipment";
import type { NeedsConfidence, Rule } from "./exercise-needs-rules";
import { BALL_RULES, BASE_RULES, SUPPORT_RULES } from "./exercise-needs-rules";
import { EXERCISE_NEEDS_OVERRIDES } from "./exercise-needs-overrides";

export type { NeedsConfidence } from "./exercise-needs-rules";

export type ExerciseNeeds =
  | {
      readonly kind: "mapped";
      readonly needs: EquipmentNeeds;
      readonly confidence: NeedsConfidence;
    }
  | { readonly kind: "unmapped" };

function firstRule(
  rules: readonly Rule[],
  name: string,
  coarse: ExerciseEquipment | null,
): Rule | undefined {
  for (const rule of rules)
    if (rule.coarse.includes(coarse) && new RegExp(rule.match, "u").test(name)) return rule;

  return undefined;
}

const RANK: Readonly<Record<NeedsConfidence, number>> = { override: 0, high: 1, medium: 2, low: 3 };

function weaker(left: NeedsConfidence, right: NeedsConfidence): NeedsConfidence {
  return RANK[left] >= RANK[right] ? left : right;
}

/** The rule result for a catalog row: the tool, then a bench or rack it is used on. */
export function ruleNeeds(name: string, coarse: ExerciseEquipment | null): ExerciseNeeds {
  const lower = name.toLowerCase();
  const base = firstRule(BALL_RULES, lower, coarse) ?? firstRule(BASE_RULES, lower, coarse);

  if (base === undefined) return { kind: "unmapped" };

  const support = firstRule(SUPPORT_RULES, lower, coarse);

  if (support === undefined)
    return { kind: "mapped", needs: base.needs, confidence: base.confidence };

  return {
    kind: "mapped",
    needs: [...base.needs, ...support.needs],
    confidence: weaker(base.confidence, support.confidence),
  };
}

/** The exercise fields the mapping reads. */
export type NeedsSource = {
  readonly id: string;
  readonly user_id: string | null;
  readonly name: string;
  readonly equipment: ExerciseEquipment | null;
};

/**
 * What an exercise needs. An own exercise falls back to its coarse equipment (any id of that kind
 * will do), because the user picked no detail; a catalog row runs the override table, then the
 * rules. Unmapped means nobody can vouch for it, and filters keep it.
 */
export function exerciseNeeds(
  exercise: Readonly<NeedsSource>,
  overrides: Readonly<Partial<Record<string, EquipmentNeeds>>>,
): ExerciseNeeds {
  if (exercise.user_id !== null) {
    const needs = fallbackNeeds(exercise.equipment);

    return needs === undefined
      ? { kind: "unmapped" }
      : { kind: "mapped", needs, confidence: "high" };
  }

  const override = overrides[exercise.id];

  if (override !== undefined) return { kind: "mapped", needs: override, confidence: "override" };

  return ruleNeeds(exercise.name, exercise.equipment);
}

/** What an exercise needs to be marked `equipment_free`: a known strength row needing no gear. */
export type EquipmentFreeSource = NeedsSource & { readonly kind: string };

/**
 * True only for an explicit bodyweight strength exercise with no gear needs. Null/unknown
 * equipment, cardio, bike, unmapped rows and bodyweight rows needing a bar, bench or dip bars
 * stay false (fail closed).
 */
export function isEquipmentFree(exercise: Readonly<EquipmentFreeSource>): boolean {
  if (exercise.equipment !== "bodyweight" || exercise.kind !== "strength") return false;

  const needs = exerciseNeeds(exercise, EXERCISE_NEEDS_OVERRIDES);

  return needs.kind === "mapped" && needs.needs.length === 0;
}
