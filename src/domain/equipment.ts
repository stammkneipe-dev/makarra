// Detailed gym equipment (ADR-038): stable ids, their groups, the coarse ExerciseEquipment each one
// counts as, and what an exercise needs. The apps own the labels.

import type { ExerciseEquipment } from "../exercise-types";

/** Every equipment id in canonical order, group by group. Never rename one; only append. */
export const EQUIPMENT_IDS = [
  "dumbbells",
  "kettlebells",
  "barbell",
  "ez_bar",
  "trap_bar",
  "bands",
  "adjustable_bench",
  "flat_bench",
  "decline_bench",
  "bench_press_rack",
  "incline_bench_press_rack",
  "decline_bench_press_rack",
  "squat_rack",
  "preacher_bench",
  "pull_up_bar",
  "dip_bars",
  "captains_chair",
  "roman_chair",
  "lat_pulldown",
  "cable",
  "cable_crossover",
  "cable_row",
  "butterfly",
  "reverse_butterfly",
  "leg_extension",
  "leg_curl",
  "leg_press",
  "chest_press",
  "smith_machine",
  "other_machines",
  "exercise_ball",
  "bosu_ball",
  "ab_wheel",
  "sled",
  "battle_ropes",
  "suspension_trainer",
] as const;

export type EquipmentId = (typeof EQUIPMENT_IDS)[number];

export type EquipmentGroup =
  | "free_weights"
  | "benches_racks"
  | "bodyweight"
  | "cables"
  | "machines"
  | "misc";

/** coarse null: a bench or rack, which no old value names; it never shows in the coarse list. */
type EquipmentInfo = { readonly group: EquipmentGroup; readonly coarse: ExerciseEquipment | null };

/** Group and coarse value per id. The coarse value is what an old app sees in Gym.equipment. */
const INFO: Readonly<Record<EquipmentId, EquipmentInfo>> = {
  dumbbells: { group: "free_weights", coarse: "dumbbell" },
  kettlebells: { group: "free_weights", coarse: "kettlebell" },
  barbell: { group: "free_weights", coarse: "barbell" },
  ez_bar: { group: "free_weights", coarse: "barbell" },
  trap_bar: { group: "free_weights", coarse: "barbell" },
  bands: { group: "free_weights", coarse: "band" },
  adjustable_bench: { group: "benches_racks", coarse: null },
  flat_bench: { group: "benches_racks", coarse: null },
  decline_bench: { group: "benches_racks", coarse: null },
  bench_press_rack: { group: "benches_racks", coarse: null },
  incline_bench_press_rack: { group: "benches_racks", coarse: null },
  decline_bench_press_rack: { group: "benches_racks", coarse: null },
  squat_rack: { group: "benches_racks", coarse: null },
  preacher_bench: { group: "benches_racks", coarse: null },
  pull_up_bar: { group: "bodyweight", coarse: "other" },
  dip_bars: { group: "bodyweight", coarse: "other" },
  captains_chair: { group: "bodyweight", coarse: "other" },
  roman_chair: { group: "bodyweight", coarse: "other" },
  lat_pulldown: { group: "cables", coarse: "cable" },
  cable: { group: "cables", coarse: "cable" },
  cable_crossover: { group: "cables", coarse: "cable" },
  cable_row: { group: "cables", coarse: "cable" },
  butterfly: { group: "machines", coarse: "machine" },
  reverse_butterfly: { group: "machines", coarse: "machine" },
  leg_extension: { group: "machines", coarse: "machine" },
  leg_curl: { group: "machines", coarse: "machine" },
  leg_press: { group: "machines", coarse: "machine" },
  chest_press: { group: "machines", coarse: "machine" },
  smith_machine: { group: "machines", coarse: "machine" },
  other_machines: { group: "machines", coarse: "machine" },
  exercise_ball: { group: "misc", coarse: "other" },
  bosu_ball: { group: "misc", coarse: "other" },
  ab_wheel: { group: "misc", coarse: "other" },
  sled: { group: "misc", coarse: "other" },
  battle_ropes: { group: "misc", coarse: "other" },
  suspension_trainer: { group: "misc", coarse: "other" },
};

/**
 * What a coarse value of an existing gym becomes (migration 0044, and an old app's PATCH). A gym
 * with a barbell usually has a bench and racks for it; "other" stands for everything without a
 * coarse value of its own. bodyweight needs nothing.
 */
const EXPANSION: Readonly<Record<ExerciseEquipment, readonly EquipmentId[]>> = {
  barbell: [
    "barbell",
    "ez_bar",
    "adjustable_bench",
    "flat_bench",
    "bench_press_rack",
    "squat_rack",
  ],
  dumbbell: ["dumbbells", "adjustable_bench", "flat_bench"],
  kettlebell: ["kettlebells"],
  cable: ["lat_pulldown", "cable", "cable_crossover", "cable_row"],
  machine: [
    "butterfly",
    "reverse_butterfly",
    "leg_extension",
    "leg_curl",
    "leg_press",
    "chest_press",
    "smith_machine",
    "other_machines",
  ],
  bodyweight: [],
  band: ["bands"],
  other: [
    "pull_up_bar",
    "dip_bars",
    "exercise_ball",
    "bosu_ball",
    "ab_wheel",
    "suspension_trainer",
  ],
};

/** Coarse values in the enum order the API has always used. */
const COARSE_ORDER: readonly ExerciseEquipment[] = [
  "barbell",
  "dumbbell",
  "kettlebell",
  "cable",
  "machine",
  "bodyweight",
  "band",
  "other",
];

/**
 * What an exercise needs: every group must meet at least one of its ids, so bench press is
 * [["barbell"], ["bench_press_rack", "flat_bench", "adjustable_bench"]]. [] needs nothing.
 */
export type EquipmentNeeds = readonly (readonly EquipmentId[])[];

export function equipmentGroup(id: EquipmentId): EquipmentGroup {
  return INFO[id].group;
}

export function coarseOf(id: EquipmentId): ExerciseEquipment | null {
  return INFO[id].coarse;
}

/** Dedupes and sorts ids into EQUIPMENT_IDS order, as the API and D1 store them. */
export function canonicalDetail(values: readonly EquipmentId[]): EquipmentId[] {
  const present = new Set(values);

  return EQUIPMENT_IDS.filter((id) => present.has(id));
}

/** The fine list an old coarse list stands for. */
export function expandCoarse(coarse: readonly ExerciseEquipment[]): EquipmentId[] {
  return canonicalDetail(coarse.flatMap((value) => EXPANSION[value]));
}

/**
 * The coarse list an old app reads for a fine list: the coarse value of each id, plus bodyweight
 * when the coarse list had it, in the old enum order.
 */
export function coarseList(
  detail: readonly EquipmentId[],
  bodyweight: boolean,
): ExerciseEquipment[] {
  const present = new Set<ExerciseEquipment | null>(detail.map((id) => coarseOf(id)));

  if (bodyweight) present.add("bodyweight");

  return COARSE_ORDER.filter((value) => present.has(value));
}

/**
 * An old app's PATCH of the coarse list onto a fine one: ids whose coarse value left the list
 * go, a coarse value new to the list brings its whole expansion, the rest stays as chosen.
 * Benches and racks have no coarse value and stay.
 */
export function applyCoarsePatch(
  detail: readonly EquipmentId[],
  coarse: readonly ExerciseEquipment[],
): EquipmentId[] {
  const kept = detail.filter((id) => {
    const value = coarseOf(id);

    return value === null || coarse.includes(value);
  });

  const had = new Set<ExerciseEquipment | null>(detail.map((id) => coarseOf(id)));
  const added = coarse.filter((value) => !had.has(value)).flatMap((value) => EXPANSION[value]);

  return canonicalDetail([...kept, ...added]);
}

/**
 * Needs of an exercise without a mapping (own exercises, rows newer than the mapping): one group
 * with every id of its coarse value. bodyweight needs nothing; null and other are undefined,
 * because nobody can say what they need.
 */
export function fallbackNeeds(coarse: ExerciseEquipment | null): EquipmentNeeds | undefined {
  if (coarse === null || coarse === "other") return undefined;

  const ids = EQUIPMENT_IDS.filter((id) => coarseOf(id) === coarse);

  return ids.length === 0 ? [] : [ids];
}

export function needsMet(needs: EquipmentNeeds, available: readonly EquipmentId[]): boolean {
  return needs.every((group) => group.some((id) => available.includes(id)));
}
