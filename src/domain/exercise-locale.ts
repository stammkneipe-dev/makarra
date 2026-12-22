import type {
  Exercise,
  ExerciseListRow,
  ExerciseSummary,
  ExerciseTranslation,
  LocalizedExercise,
} from "../types";
import { isEquipmentFree } from "./exercise-needs";
import type { Locale } from "./locale";

/** The name half of localizeExercise, for list rows read without steps (#127). */
export function summarizeExercise(
  exercise: Readonly<ExerciseListRow>,
  locale: Locale,
  translatedName?: string,
): ExerciseSummary {
  const equipmentFree = isEquipmentFree(exercise);

  if (exercise.user_id !== null || locale === "en")
    return { ...exercise, equipment_free: equipmentFree, display_name: exercise.name };

  if (locale === "de")
    return {
      ...exercise,
      equipment_free: equipmentFree,
      display_name: exercise.name_de ?? exercise.name,
    };

  return {
    ...exercise,
    equipment_free: equipmentFree,
    display_name: translatedName ?? exercise.name,
  };
}

/**
 * The exercise in the request's language (ADR-019). Own exercises keep their own name. A catalog
 * row shows German from name_de, other languages from its translation, and English otherwise;
 * steps fall back to English when the language has none for this exercise.
 */
export function localizeExercise(
  exercise: Readonly<Exercise>,
  locale: Locale,
  translation?: Readonly<ExerciseTranslation>,
): LocalizedExercise {
  const equipmentFree = isEquipmentFree(exercise);

  if (exercise.user_id !== null || locale === "en")
    return {
      ...exercise,
      equipment_free: equipmentFree,
      display_name: exercise.name,
      display_instructions: exercise.instructions,
    };

  if (locale === "de")
    return {
      ...exercise,
      equipment_free: equipmentFree,
      display_name: exercise.name_de ?? exercise.name,
      display_instructions:
        exercise.instructions_de.length > 0 ? exercise.instructions_de : exercise.instructions,
    };

  return {
    ...exercise,
    equipment_free: equipmentFree,
    display_name: translation?.name ?? exercise.name,
    display_instructions:
      translation !== undefined && translation.instructions.length > 0
        ? translation.instructions
        : exercise.instructions,
  };
}
