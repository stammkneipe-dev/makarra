// Programs and program runs (ADR Trainingspläne), collected apart so paths-b.ts stays at ten imports.
import { nextPlanSchema, pathsProgramRuns } from "./paths-program-runs";
import { pathsPrograms } from "./paths-programs";
import { schemasProgramRuns } from "./schemas-program-runs";
import { readyWorkoutPaths, readyWorkoutSchemas } from "./ready-workouts";
import { schemasPrograms } from "./schemas-programs";

export const programPaths = { ...pathsPrograms, ...pathsProgramRuns, ...readyWorkoutPaths };

export const programSchemas = {
  ...schemasPrograms,
  ...schemasProgramRuns,
  ...nextPlanSchema,
  ...readyWorkoutSchemas,
};
