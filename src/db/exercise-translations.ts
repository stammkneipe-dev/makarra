import { localizeExercise } from "../domain/exercise-locale";
import type { Locale, TranslatedLocale } from "../domain/locale";
import { exerciseTranslationRowSchema } from "../exercise-schemas";
import type { Exercise, ExerciseTranslation, LocalizedExercise } from "../types";

function stored(locale: Locale): TranslatedLocale | undefined {
  return locale === "en" || locale === "de" ? undefined : locale;
}

/** The locale's rows of exercise_translations, by exercise id; one id, or the whole locale. */
async function translations(
  db: Readonly<D1Database>,
  locale: TranslatedLocale,
  exerciseId: string | undefined,
): Promise<Map<string, ExerciseTranslation>> {
  const sql =
    "SELECT exercise_id, name, instructions FROM exercise_translations WHERE locale = ?1" +
    (exerciseId === undefined ? "" : " AND exercise_id = ?2");

  const statement = db.prepare(sql);

  const bound =
    exerciseId === undefined ? statement.bind(locale) : statement.bind(locale, exerciseId);

  const result = await bound.all();

  const byId = new Map<string, ExerciseTranslation>();

  for (const raw of result.results) {
    const row = exerciseTranslationRowSchema.parse(raw);

    byId.set(row.exercise_id, row);
  }

  return byId;
}

/** The exercises with display_name and display_instructions in the locale (ADR-019). */
export async function localizedExercises(
  db: Readonly<D1Database>,
  exercises: readonly Readonly<Exercise>[],
  locale: Locale,
): Promise<LocalizedExercise[]> {
  const language = stored(locale);
  const single = exercises.length === 1 ? exercises[0]?.id : undefined;

  const byId =
    language === undefined || exercises.every((exercise) => exercise.user_id !== null)
      ? new Map<string, ExerciseTranslation>()
      : await translations(db, language, single);

  return exercises.map((exercise) => localizeExercise(exercise, locale, byId.get(exercise.id)));
}

export async function localizedExercise(
  db: Readonly<D1Database>,
  exercise: Readonly<Exercise>,
  locale: Locale,
): Promise<LocalizedExercise> {
  const [localized] = await localizedExercises(db, [exercise], locale);

  return localized ?? localizeExercise(exercise, locale);
}
