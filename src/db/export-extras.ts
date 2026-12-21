import type { EndurancePlanExport } from "../endurance-plan-schemas";
import type { Measurement } from "../measurement-types";
import type { ProgressPhoto } from "../photo-types";
import type { Bodyweight } from "../types";
import { allBodyweight } from "./bodyweight";
import { listEndurancePlansForExport } from "./endurance-plans";
import { allMeasurements } from "./measurements";
import { allPhotos } from "./photos";

import { templatesOf } from "./trainer-templates";
import type { SavedTemplate } from "../trainer-template-schemas";

export type ExportExtras = {
  trainer_templates: SavedTemplate[];
  bodyweight: Bodyweight[];
  measurements: Measurement[];
  progress_photos: ProgressPhoto[];
  endurance_plans: EndurancePlanExport[];
};

/** The owned rows that are not part of the original export document. */
export async function exportExtras(
  db: Readonly<D1Database>,
  userId: string,
): Promise<ExportExtras> {
  const [bodyweight, measurements, progressPhotos, trainerTemplates, endurancePlans] =
    await Promise.all([
      allBodyweight(db, userId),
      allMeasurements(db, userId),
      allPhotos(db, userId),
      templatesOf(db, userId),
      listEndurancePlansForExport(db, userId),
    ]);

  return {
    trainer_templates: trainerTemplates,
    bodyweight,
    measurements,
    progress_photos: progressPhotos,
    endurance_plans: endurancePlans,
  };
}
