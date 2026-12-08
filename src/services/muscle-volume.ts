import { volumeSetsInWindow } from "../db/muscle-volume";
import { berlinToday, weekWindow } from "../domain/dates";
import { muscleVolume } from "../domain/muscle-volume";
import type { MuscleVolume } from "../muscle-types";

/** The same ISO-week window as /api/stats/weeks. */
export async function muscleVolumeFor(
  db: Readonly<D1Database>,
  userId: string,
  now: number,
  weeks: number,
): Promise<MuscleVolume> {
  const spans = weekWindow(berlinToday(now), weeks);
  const from = spans.at(0)?.week_start ?? "";
  const to = spans.at(-1)?.week_end ?? "";

  return muscleVolume(spans, await volumeSetsInWindow(db, userId, from, to));
}
