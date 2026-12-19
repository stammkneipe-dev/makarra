import { STALE_MS } from "./bearer";
import { sweepCoach } from "./db/ai-coach";
import { sweepExpiredAuthRows } from "./db/auth-hygiene";
import { activeRuns, scheduleRun } from "./db/program-schedule";
import { generateRoutinePlans, routineUserIds } from "./db/routines";
import { berlinToday } from "./domain/dates";
import { requestLocale } from "./domain/locale";

/**
 * The daily cron: sweeps expired auth rows, then plans the next 7 days of every active routine,
 * then of every active program run. Users run one after another, and a failure for one user is
 * logged without stopping the rest.
 */
export async function runRoutines(db: Readonly<D1Database>, now: number): Promise<void> {
  const today = berlinToday(now);
  const nowIso = new Date(now).toISOString();
  const locale = requestLocale();

  try {
    await sweepCoach(db, now);
  } catch {
    console.error("coach sweep failed");
  }

  try {
    await sweepExpiredAuthRows(db, {
      nowIso,
      keyStaleBeforeIso: new Date(now - STALE_MS).toISOString(),
    });
  } catch (error) {
    console.error("auth hygiene sweep failed", error);
  }

  for (const userId of await routineUserIds(db)) {
    try {
      // oxlint-disable-next-line no-await-in-loop -- sequential keeps D1 load flat; users are few.
      await generateRoutinePlans(db, userId, today, nowIso, locale);
    } catch (error) {
      console.error("routine generation failed", userId, error);
    }
  }

  for (const run of await activeRuns(db)) {
    try {
      // oxlint-disable-next-line no-await-in-loop -- sequential keeps D1 load flat; runs are few.
      await scheduleRun(db, run.user_id, run.id, today, nowIso, locale);
    } catch (error) {
      console.error("program planning failed", run.user_id, run.id, error);
    }
  }
}
