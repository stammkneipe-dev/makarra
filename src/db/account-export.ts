import type { ProgramAccountExport } from "../program-types";
import { findProfile, findUser, listIdentities } from "./account";
import { allBodyweight } from "./bodyweight";
import { allExerciseSettings } from "./exercise-settings";
import { ownExercises } from "./exercises";
import { listPlans } from "./plans";
import { programsWhere } from "./programs";
import { listRuns } from "./program-runs";
import { allSessions } from "./sessions";
import { listTemplates } from "./templates";

/** Everything the user owns, in one document; undefined when the user is gone. */
export async function accountExport(
  db: Readonly<D1Database>,
  userId: string,
  locale: Parameters<typeof listRuns>[3],
): Promise<ProgramAccountExport | undefined> {
  const [
    user,
    profile,
    identities,
    exercises,
    sessions,
    bodyweight,
    plans,
    templates,
    programs,
    runs,
    settings,
  ] = await Promise.all([
    findUser(db, userId),
    findProfile(db, userId),
    listIdentities(db, userId),
    ownExercises(db, userId, locale),
    allSessions(db, userId, locale),
    allBodyweight(db, userId),
    listPlans(db, userId, null, null, locale),
    listTemplates(db, userId, locale),
    programsWhere(db, "p.user_id = ?2", [userId], locale),
    listRuns(db, userId, "0000-00-00", locale),
    allExerciseSettings(db, userId),
  ]);

  if (user === undefined || profile === undefined) return undefined;

  return {
    user,
    profile,
    identities,
    exercises,
    sessions,
    bodyweight,
    plans,
    templates,
    programs,
    program_runs: runs,
    exercise_settings: settings,
  };
}
