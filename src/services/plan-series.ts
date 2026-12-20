import type { Locale } from "../domain/locale";
import type { SeriesPreviewBody } from "../plan-series-schemas";
import { prepareSeries } from "./plan-series-prepare";
import type { SeriesPreviewResult } from "./plan-series-types";

export type {
  SeriesApplied,
  SeriesApplyResult,
  SeriesPreviewResult,
  SeriesPreviewView,
} from "./plan-series-types";

export { applySeries } from "./plan-series-apply";

/** POST /api/plan-series/preview: read-only preview of a routine or run change. */
export async function previewSeries(
  db: Readonly<D1Database>,
  input: Readonly<SeriesPreviewBody>,
  userId: string,
  today: string,
  locale: Locale,
): Promise<SeriesPreviewResult> {
  const result = await prepareSeries(db, input, userId, today, locale);

  if (!result.ok) return result;

  return {
    ok: true,
    preview: { ...result.prepared.preview, change: result.prepared.change },
  };
}
