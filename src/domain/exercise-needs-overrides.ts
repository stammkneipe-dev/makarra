// Reviewed fixes for catalog exercises the rules in exercise-needs.ts map wrong (ADR-038). Key is
// the catalog id; the value replaces the rule result. Keep it sorted by id.

import type { EquipmentNeeds } from "./equipment";

export const EXERCISE_NEEDS_OVERRIDES = {
  "bench-sprint": [["flat_bench", "adjustable_bench"]],
  "bodyweight-flyes": [["ez_bar", "barbell"]],
  "bodyweight-walking-lunge": [],
  "chest-stretch-on-stability-ball": [["exercise_ball"]],
  "close-grip-ez-bar-curl-with-band": [["ez_bar", "barbell"], ["bands"]],
  "close-grip-ez-bar-press": [
    ["ez_bar", "barbell"],
    ["flat_bench", "adjustable_bench"],
  ],
  "donkey-calf-raises": [],
  "dumbbell-one-arm-upright-row": [["dumbbells"]],
  "dumbbell-seated-box-jump": [["dumbbells"]],
  "hack-squat": [["other_machines", "leg_press"]],
  "hug-a-ball": [["exercise_ball"]],
  "lying-close-grip-barbell-triceps-press-to-chin": [
    ["ez_bar", "barbell"],
    ["flat_bench", "adjustable_bench"],
  ],
  "lying-triceps-press": [
    ["ez_bar", "barbell"],
    ["flat_bench", "adjustable_bench"],
  ],
  "mountain-climbers": [],
  pyramid: [["exercise_ball"]],
  "reverse-barbell-preacher-curls": [["ez_bar", "barbell"], ["preacher_bench"]],
  "seated-band-hamstring-curl": [["bands"]],
  "spider-curl": [
    ["ez_bar", "barbell"],
    ["adjustable_bench", "preacher_bench"],
  ],
  "torso-rotation": [["exercise_ball"]],
  "weighted-sit-ups-with-bands": [["bands"], ["decline_bench", "adjustable_bench"]],
} satisfies Readonly<Record<string, EquipmentNeeds>>;
