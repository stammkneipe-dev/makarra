// Programs and program runs (ADR Trainingspläne), collected apart so paths-b.ts stays at ten imports.
import { pathsPrograms } from "./paths-programs";
import { schemasPrograms } from "./schemas-programs";

export const programPaths = { ...pathsPrograms };

export const programSchemas = { ...schemasPrograms };
