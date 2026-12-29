import type { Muscle } from "../muscle-types";
import type { ExerciseKind, ExerciseMeasure, SetEntry } from "../types";
import type { Locale } from "./locale";
import { MUSCLES } from "./muscles";
import { setKindOf } from "./set-kind";

/** Strava stores a description as plain text. Longer text is omitted rather than cut mid-line. */
const LIMIT = 2000;

const HEADING: Record<Locale, string> = {
  de: "Muskeln",
  en: "Muscles",
  es: "Músculos",
  pt: "Músculos",
  uk: "М'язи",
  ar: "العضلات",
};

const LABEL: Record<Locale, Record<Muscle, string>> = {
  de: {
    chest: "Brust",
    back: "Rücken",
    shoulders: "Schultern",
    biceps: "Bizeps",
    triceps: "Trizeps",
    forearms: "Unterarme",
    quads: "Quadrizeps",
    hamstrings: "Beinbeuger",
    glutes: "Gesäß",
    calves: "Waden",
    abs: "Bauch",
  },
  en: {
    chest: "Chest",
    back: "Back",
    shoulders: "Shoulders",
    biceps: "Biceps",
    triceps: "Triceps",
    forearms: "Forearms",
    quads: "Quads",
    hamstrings: "Hamstrings",
    glutes: "Glutes",
    calves: "Calves",
    abs: "Abs",
  },
  es: {
    chest: "Pecho",
    back: "Espalda",
    shoulders: "Hombros",
    biceps: "Bíceps",
    triceps: "Tríceps",
    forearms: "Antebrazos",
    quads: "Cuádriceps",
    hamstrings: "Isquiotibiales",
    glutes: "Glúteos",
    calves: "Gemelos",
    abs: "Abdominales",
  },
  pt: {
    chest: "Peito",
    back: "Costas",
    shoulders: "Ombros",
    biceps: "Bíceps",
    triceps: "Tríceps",
    forearms: "Antebraços",
    quads: "Quadríceps",
    hamstrings: "Posteriores",
    glutes: "Glúteos",
    calves: "Panturrilhas",
    abs: "Abdômen",
  },
  uk: {
    chest: "Груди",
    back: "Спина",
    shoulders: "Плечі",
    biceps: "Біцепс",
    triceps: "Трицепс",
    forearms: "Передпліччя",
    quads: "Квадрицепс",
    hamstrings: "Задня поверхня стегна",
    glutes: "Сідниці",
    calves: "Литки",
    abs: "Прес",
  },
  ar: {
    chest: "الصدر",
    back: "الظهر",
    shoulders: "الكتفان",
    biceps: "العضلة ذات الرأسين",
    triceps: "العضلة ثلاثية الرؤوس",
    forearms: "الساعدان",
    quads: "عضلات الفخذ الأمامية",
    hamstrings: "عضلات خلف الفخذ",
    glutes: "الأرداف",
    calves: "السمانة",
    abs: "البطن",
  },
};

/** What the description reads. Notes, warm-ups and effort ratings stay outside. */
export type DescribedExercise = {
  readonly exercise_id: string;
  readonly exercise_display_name: string;
  readonly exercise_measure: ExerciseMeasure;
  readonly sets: readonly Readonly<SetEntry>[];
};

function kilograms(value: number): string {
  return Number.isInteger(value) ? String(value) : String(value);
}

function setLine(
  set: Readonly<SetEntry>,
  kind: ReturnType<typeof setKindOf> | "unknown",
): string | null {
  const interval = kind === "time" || kind === "cardio";
  const weight = kind === "cardio" || set.weight_kg <= 0 ? null : kilograms(set.weight_kg);
  const reps = interval || set.reps <= 0 ? null : String(set.reps);
  const duration = set.duration_s !== null && set.duration_s > 0 ? set.duration_s + " s" : null;
  const distance = set.distance_m !== null && set.distance_m > 0 ? set.distance_m + " m" : null;

  if (weight !== null && reps !== null) return weight + " kg × " + reps;

  if (weight !== null && duration !== null) return weight + " kg × " + duration;

  if (reps !== null) return reps;

  if (duration !== null && distance !== null) return distance + ", " + duration;

  if (duration !== null) return duration;

  if (distance !== null) return distance;

  return null;
}

function collapsed(lines: readonly string[]): string[] {
  const grouped: string[] = [];
  let previous = "";
  let count = 0;

  function flush() {
    if (count === 0) return;

    grouped.push(count === 1 ? previous : count + " × " + previous);
  }

  for (const line of lines) {
    if (line === previous) {
      count += 1;
      continue;
    }

    flush();
    previous = line;
    count = 1;
  }

  flush();

  return grouped;
}

function exerciseBlock(
  exercise: Readonly<DescribedExercise>,
  catalog: Readonly<Record<string, ExerciseKind>>,
): string | null {
  const catalogKind = catalog[exercise.exercise_id];

  const kind =
    catalogKind === undefined
      ? "unknown"
      : (setKindOf({ kind: catalogKind, measure: exercise.exercise_measure }) ?? "unknown");

  const lines = exercise.sets.flatMap((set) => {
    const line = setLine(set, kind);

    return line === null ? [] : [line];
  });

  const name = exercise.exercise_display_name.trim();

  if (name === "" || lines.length === 0) return null;

  return [name, ...collapsed(lines)].join("\n");
}

function muscleLine(
  exercises: readonly Readonly<DescribedExercise>[],
  primary: Readonly<Record<string, readonly Muscle[]>>,
  locale: Locale,
): string | null {
  const trained = new Set<Muscle>();

  for (const exercise of exercises) {
    for (const muscle of primary[exercise.exercise_id] ?? []) trained.add(muscle);
  }

  const names = MUSCLES.flatMap((muscle) => (trained.has(muscle) ? [LABEL[locale][muscle]] : []));

  if (names.length === 0) return null;

  return HEADING[locale] + ": " + names.join(", ");
}

/**
 * Work sets and primary muscles for the Strava description. Warm-ups, notes, effort and ids stay
 * out. Null when there is nothing safe to show or the text would exceed Strava's field.
 */
export function describeStravaWorkout(
  exercises: readonly Readonly<DescribedExercise>[],
  catalog: Readonly<Record<string, ExerciseKind>>,
  primary: Readonly<Record<string, readonly Muscle[]>>,
  locale: Locale,
): string | null {
  const blocks = exercises.flatMap((exercise) => {
    const block = exerciseBlock(exercise, catalog);

    return block === null ? [] : [block];
  });

  if (blocks.length === 0) return null;

  const muscles = muscleLine(exercises, primary, locale);

  const body = blocks.join("\n\n");

  const withMuscles = muscles === null ? body : body + "\n\n" + muscles;

  if (withMuscles.length <= LIMIT) return withMuscles;

  if (body.length <= LIMIT) return body;

  const kept: string[] = [];

  for (const block of blocks) {
    const next = kept.length === 0 ? block : kept.join("\n\n") + "\n\n" + block;

    if (next.length > LIMIT) break;

    kept.push(block);
  }

  return kept.length === 0 ? null : kept.join("\n\n");
}
