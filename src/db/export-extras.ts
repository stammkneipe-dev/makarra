import type { Measurement } from "../measurement-types";
import type { ProgressPhoto } from "../photo-types";
import type { Bodyweight } from "../types";
import { allBodyweight } from "./bodyweight";
import { allMeasurements } from "./measurements";
import { allPhotos } from "./photos";

export type ExportExtras = {
  bodyweight: Bodyweight[];
  measurements: Measurement[];
  progress_photos: ProgressPhoto[];
};

/** The owned rows that are not part of the original export document. */
export async function exportExtras(
  db: Readonly<D1Database>,
  userId: string,
): Promise<ExportExtras> {
  const [bodyweight, measurements, progressPhotos] = await Promise.all([
    allBodyweight(db, userId),
    allMeasurements(db, userId),
    allPhotos(db, userId),
  ]);

  return { bodyweight, measurements, progress_photos: progressPhotos };
}
