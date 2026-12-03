import { z } from "zod";
import { isMuscle } from "./domain/muscles";
import type { ExerciseMuscle } from "./muscle-types";

const entrySchema = z.object({ muscle: z.string(), role: z.enum(["primary", "secondary"]) });

// A malformed entry reads as null, so one bad entry does not cost the others.
const columnSchema = z.array(z.union([entrySchema, z.unknown().transform(() => null)]));

/** exercises.muscles as JSON. A broken value reads as no muscles, an unknown id drops out. */
export function musclesFromColumn(column: string): readonly ExerciseMuscle[] {
  try {
    const parsed = columnSchema.safeParse(JSON.parse(column));

    if (!parsed.success) return [];

    return parsed.data.flatMap((entry) =>
      entry !== null && isMuscle(entry.muscle) ? [{ muscle: entry.muscle, role: entry.role }] : [],
    );
  } catch {
    return [];
  }
}
