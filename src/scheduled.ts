import { generateRoutinePlans, routineUserIds } from "./db/routines";
import { berlinToday } from "./domain/dates";

/**
 * The daily cron: plans the next 7 days of every active routine. Users run one after another, and
 * a failure for one user is logged without stopping the rest.
 */
export async function runRoutines(db: Readonly<D1Database>, now: number): Promise<void> {
  const today = berlinToday(now);
  const nowIso = new Date(now).toISOString();

  for (const userId of await routineUserIds(db)) {
    try {
      // oxlint-disable-next-line no-await-in-loop -- sequential keeps D1 load flat; users are few.
      await generateRoutinePlans(db, userId, today, nowIso);
    } catch (error) {
      console.error("routine generation failed", userId, error);
    }
  }
}
