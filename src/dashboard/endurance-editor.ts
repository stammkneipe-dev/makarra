import type { EnduranceSummary } from "../domain/endurance-recipe";
import type { EndurancePlan } from "../endurance-plan-schemas";
import { ENDURANCE_CORE } from "./endurance-editor-core";
import { ENDURANCE_RENDER } from "./endurance-editor-render";
import { ENDURANCE_SAVE } from "./endurance-editor-save";
import { ENDURANCE_CSS, enduranceSheet } from "./endurance-editor-sheet";

export { ENDURANCE_CSS, enduranceSheet };

/** One trainer-authored endurance draft as the sheet reads it back. */
export type PanelEndurancePlan = EndurancePlan & Readonly<{ summary?: EnduranceSummary }>;

/** The sheet's browser code, assembled from its parts. */
export const ENDURANCE_SCRIPT = ENDURANCE_CORE + ENDURANCE_RENDER + ENDURANCE_SAVE;
