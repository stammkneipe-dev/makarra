import type { Measurement } from "./measurement-types";
import type { ProgressPhoto } from "./photo-types";
import type { ProgramAccountExport } from "./program-types";

/** ProgramAccountExport plus the newer owned facts, which src/types.ts has no room for. */
export type AccountExportDocument = ProgramAccountExport & {
  measurements: Measurement[];
  /** Metadata only: the image bytes stay in the private bucket. */
  progress_photos: ProgressPhoto[];
};
