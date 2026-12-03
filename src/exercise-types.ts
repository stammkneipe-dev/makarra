// Exercise shapes (ADR-013); src/types.ts re-exports them.

import type { ExerciseMuscle } from "./muscle-types";

/** strength and cardio go into strength sessions and plans; bike is a session of its own (ADR-005). */
export type ExerciseKind = "strength" | "bike" | "cardio";

export type AttachableKind = "strength" | "cardio";

export type Exercise = {
  id: string;
  user_id: string | null;
  name: string;
  muscle_group: string;
  kind: ExerciseKind;
  video_url: string | null;
  /** German catalog name; null for custom exercises. */
  name_de: string | null;
  instructions: readonly string[];
  instructions_de: readonly string[];
  /** How-to images at https://images.makarra.stammkneipe.dev/<id>/<n>.jpg for n below this. */
  image_count: number;
  created_at: string;
  /** Empty for custom, cardio and bike exercises (ADR-011). */
  muscles: readonly ExerciseMuscle[];
};
