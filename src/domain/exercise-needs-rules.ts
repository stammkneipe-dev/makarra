// The rule tables of exercise-needs.ts (ADR-038): what a catalog name and coarse equipment need.

import type { ExerciseEquipment } from "../exercise-types";
import type { EquipmentId, EquipmentNeeds } from "./equipment";

/** How sure a rule or the mapping is; override is a reviewed row of the override table. */
export type NeedsConfidence = "override" | "high" | "medium" | "low";

export type Rule = {
  /** Coarse equipment the rule applies to; null is a catalog row without one. */
  readonly coarse: readonly (ExerciseEquipment | null)[];
  /** A regular expression source, matched against the lower-case English name. */
  readonly match: string;
  readonly needs: EquipmentNeeds;
  readonly confidence: NeedsConfidence;
};

const BENCH: readonly EquipmentId[] = ["flat_bench", "adjustable_bench"];
const FREE: readonly (ExerciseEquipment | null)[] = ["barbell", "dumbbell", "kettlebell", "cable"];
const ANY_PULLEY: readonly EquipmentId[] = ["cable", "cable_crossover"];
const HIGH_PULLEY: readonly EquipmentId[] = ["cable", "cable_crossover", "lat_pulldown"];
const LOW_PULLEY: readonly EquipmentId[] = ["cable", "cable_crossover", "cable_row"];

/** Chin-up names, without matching "machine" or stretches like "Chin To Chest Stretch". */
const CHIN_UP = "chin[ -]?ups?|\\bchins\\b|gorilla chin";

/** The tool itself, first match wins. Order matters: specific names before broad ones. */
export const BASE_RULES: readonly Rule[] = [
  { coarse: ["machine"], match: "smith", needs: [["smith_machine"]], confidence: "high" },
  {
    coarse: ["machine"],
    match: "leg press|calf press",
    needs: [["leg_press"]],
    confidence: "high",
  },
  { coarse: ["machine"], match: "leg extension", needs: [["leg_extension"]], confidence: "high" },
  { coarse: ["machine"], match: "leg curl", needs: [["leg_curl"]], confidence: "high" },
  {
    coarse: ["machine"],
    match: "reverse machine fly",
    needs: [["reverse_butterfly"]],
    confidence: "high",
  },
  { coarse: ["machine"], match: "butterfly", needs: [["butterfly"]], confidence: "high" },
  {
    coarse: ["machine"],
    match: "chest press|bench press",
    needs: [["chest_press"]],
    confidence: "high",
  },
  { coarse: ["machine"], match: ".", needs: [["other_machines"]], confidence: "medium" },
  {
    coarse: ["cable"],
    match: "straight-arm pulldown",
    needs: [HIGH_PULLEY],
    confidence: "high",
  },
  {
    coarse: ["cable"],
    match: "pulldown|pull-down",
    needs: [["lat_pulldown"]],
    confidence: "high",
  },
  {
    coarse: ["cable"],
    match: "seated.*row|elevated cable row|low pulley row|shotgun row",
    needs: [LOW_PULLEY],
    confidence: "high",
  },
  {
    coarse: ["cable"],
    match: "high pulley row",
    needs: [HIGH_PULLEY],
    confidence: "high",
  },
  {
    coarse: ["cable"],
    match: "crossover|iron cross|fly|flye",
    needs: [["cable_crossover"]],
    confidence: "high",
  },
  { coarse: ["cable"], match: ".", needs: [ANY_PULLEY], confidence: "medium" },
  {
    coarse: ["barbell", null],
    match: "ez-bar|ez bar|e-z",
    needs: [["ez_bar", "barbell"]],
    confidence: "high",
  },
  { coarse: ["barbell", "other"], match: "trap bar", needs: [["trap_bar"]], confidence: "high" },
  { coarse: ["barbell"], match: ".", needs: [["barbell"]], confidence: "high" },
  { coarse: ["dumbbell"], match: ".", needs: [["dumbbells"]], confidence: "high" },
  { coarse: ["kettlebell"], match: ".", needs: [["kettlebells"]], confidence: "high" },
  {
    coarse: ["band"],
    match: "pull-up|pullup|" + CHIN_UP,
    needs: [["bands"], ["pull_up_bar"]],
    confidence: "high",
  },
  { coarse: ["band"], match: ".", needs: [["bands"]], confidence: "high" },
  {
    coarse: ["bodyweight", "other"],
    match: "bench dip",
    needs: [BENCH],
    confidence: "high",
  },
  {
    coarse: ["bodyweight", "other"],
    match: "parallel bars|hanging leg raise|hanging pike",
    needs: [["captains_chair", "pull_up_bar", "dip_bars"]],
    confidence: "medium",
  },
  {
    coarse: ["bodyweight", "other", null],
    match: "pull-up|pullup|pull up|" + CHIN_UP + "|muscle up|scapular pull",
    needs: [["pull_up_bar"]],
    confidence: "high",
  },
  {
    coarse: ["bodyweight", "other"],
    match: "ring dip",
    needs: [["suspension_trainer", "dip_bars"]],
    confidence: "medium",
  },
  {
    coarse: ["bodyweight", "other"],
    match: "dip",
    needs: [["dip_bars"]],
    confidence: "high",
  },
  {
    coarse: ["bodyweight", "other"],
    match: "no hyperextension bench",
    needs: [],
    confidence: "high",
  },
  {
    coarse: ["bodyweight", "other", null],
    match: "hyperextension",
    needs: [["roman_chair"]],
    confidence: "high",
  },
  {
    coarse: ["bodyweight", null],
    match: "^decline",
    needs: [["decline_bench", "adjustable_bench"]],
    confidence: "high",
  },
  {
    coarse: ["bodyweight", "other", null],
    match: "inverted row",
    needs: [["squat_rack", "smith_machine", "suspension_trainer"]],
    confidence: "medium",
  },
  {
    coarse: ["bodyweight"],
    match: "flat bench|bench jump|bench sprint",
    needs: [BENCH],
    confidence: "high",
  },
  { coarse: ["bodyweight"], match: ".", needs: [], confidence: "high" },
  { coarse: ["other"], match: "sled", needs: [["sled"]], confidence: "high" },
  { coarse: ["other"], match: "battling rope", needs: [["battle_ropes"]], confidence: "high" },
  {
    coarse: ["other"],
    match: "suspended|with straps",
    needs: [["suspension_trainer"]],
    confidence: "high",
  },
  { coarse: ["other"], match: "ab roller", needs: [["ab_wheel"]], confidence: "high" },
  {
    coarse: ["other"],
    match: "farmer",
    needs: [["dumbbells", "trap_bar", "kettlebells"]],
    confidence: "medium",
  },
  {
    coarse: ["other"],
    match: "plate|axle|chain",
    needs: [["barbell"]],
    confidence: "low",
  },
];

/** A bench or rack on top of the tool, for free weights and cables; first match wins. */
export const SUPPORT_RULES: readonly Rule[] = [
  { coarse: FREE, match: "preacher", needs: [["preacher_bench"]], confidence: "high" },
  {
    coarse: ["barbell"],
    match: "incline.*(bench press|press)",
    needs: [["incline_bench_press_rack", "adjustable_bench"]],
    confidence: "high",
  },
  {
    coarse: ["barbell"],
    match: "decline.*(bench press|press)",
    needs: [["decline_bench_press_rack", "decline_bench"]],
    confidence: "high",
  },
  {
    coarse: ["barbell"],
    match: "bench press|guillotine|board press|jm press",
    needs: [["bench_press_rack", "flat_bench", "adjustable_bench"]],
    confidence: "high",
  },
  {
    coarse: ["barbell"],
    match: "squat|good morning|shoulder press|military press|lunge|step-up",
    needs: [["squat_rack", "smith_machine"]],
    confidence: "medium",
  },
  { coarse: FREE, match: "incline", needs: [["adjustable_bench"]], confidence: "high" },
  {
    coarse: FREE,
    match: "decline",
    needs: [["decline_bench", "adjustable_bench"]],
    confidence: "high",
  },
  {
    coarse: FREE,
    match: "bench|flye|fly\\b|pullover|lying|skullcrusher|seated|one-arm.*row|chest-supported",
    needs: [BENCH],
    confidence: "medium",
  },
];

/** Catalog rows without coarse equipment whose name names a ball the list knows. */
export const BALL_RULES: readonly Rule[] = [
  { coarse: [null, "other"], match: "bosu", needs: [["bosu_ball"]], confidence: "high" },
  {
    coarse: [null, "other"],
    match: "exercise ball|physioball|ball leg curl|weighted ball|balance",
    needs: [["exercise_ball"]],
    confidence: "medium",
  },
];
