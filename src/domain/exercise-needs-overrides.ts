// Reviewed fixes for catalog exercises the rules in exercise-needs.ts map wrong (ADR-038). Key is
// the catalog id; the value replaces the rule result. Keep it sorted by id.

import type { EquipmentNeeds } from "./equipment";

export const EXERCISE_NEEDS_OVERRIDES = {
  "bench-sprint": [["flat_bench", "adjustable_bench"]],
  "bodyweight-walking-lunge": [],
  "donkey-calf-raises": [],
  "dumbbell-one-arm-upright-row": [["dumbbells"]],
  "dumbbell-seated-box-jump": [["dumbbells"]],
  "hack-squat": [["other_machines", "leg_press"]],
  "lying-triceps-press": [
    ["ez_bar", "barbell"],
    ["flat_bench", "adjustable_bench"],
  ],
  "mountain-climbers": [],
  "reverse-barbell-preacher-curls": [["ez_bar", "barbell"], ["preacher_bench"]],
  "seated-band-hamstring-curl": [["bands"]],
  "spider-curl": [
    ["ez_bar", "barbell"],
    ["adjustable_bench", "preacher_bench"],
  ],
  "weighted-sit-ups-with-bands": [["bands"], ["decline_bench", "adjustable_bench"]],
} satisfies Readonly<Record<string, EquipmentNeeds>>;
