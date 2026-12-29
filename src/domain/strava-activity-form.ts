import type { StravaPreview, StravaSummary } from "./strava-preview";

/** The visibility choices the publish dialog offers; the account default sends no field. */
export type StravaVisibility = "account_default" | "followers_only" | "only_me";

/** The only visibility values POST /activities accepts; the account default omits the field. */
export type StravaVisibilityParameter = "followers_only" | "only_me";

/** Form fields this export may send, in send order. Nothing else is allowed. */
export type StravaActivityField =
  | "name"
  | "sport_type"
  | "start_date_local"
  | "elapsed_time"
  | "distance"
  | "description"
  | "visibility";

/** One form field; the value is already the exact wire string. */
export type StravaActivityFieldEntry = readonly [StravaActivityField, string];

/** The exact POST /activities form: allowed fields only, never ids, notes, warm-ups or a plan. */
export type StravaActivityForm = readonly StravaActivityFieldEntry[];

/** A contradiction inside an approved summary; the caller resolves it, never this function. */
export type StravaSummaryIssue =
  | { readonly field: "start"; readonly problem: "invalid_local" | "invalid_offset" }
  | { readonly field: "elapsed_time"; readonly problem: "not_positive" }
  | { readonly field: "distance"; readonly problem: "invalid_distance" }
  | { readonly field: "name"; readonly problem: "empty" }
  | { readonly field: "description"; readonly problem: "too_long" };

/** Why no form can be prepared. */
export type StravaRequestIssue =
  | { readonly field: "preview"; readonly problem: "incomplete" | "invalid" }
  | { readonly field: "confirmed"; readonly problem: "not_confirmed" }
  | StravaSummaryIssue
  | { readonly field: "visibility"; readonly problem: "invalid" };

export type StravaActivityRequestInput = {
  /** The local preview of one recorded session; only a ready preview can be sent. */
  readonly preview: StravaPreview;
  /** The user's explicit confirmation of this one activity; nothing derives it. */
  readonly confirmed: boolean;
  /** The dialog's visibility choice; the synthetic pilot picks only_me. */
  readonly visibility: StravaVisibility;
  /** Work-set text. Null omits the field. Longer than 2000 characters is refused. */
  readonly description?: string | null;
};

export type StravaActivityRequest =
  | { readonly status: "refused"; readonly issues: readonly StravaRequestIssue[] }
  | { readonly status: "ready"; readonly form: StravaActivityForm };

/** The confirmed wall clock of S1: YYYY-MM-DDTHH:MM, no seconds yet. */
const LOCAL_START = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/u;

/**
 * Maps a dialog choice to the API parameter. The account default is null, which omits the
 * field. Anything outside the three choices is refused, never mapped down to a weaker one.
 */
function visibilityParameter(
  choice: StravaVisibility,
): StravaVisibilityParameter | null | "invalid" {
  switch (choice) {
    case "account_default":
      return null;
    case "followers_only":
      return "followers_only";
    case "only_me":
      return "only_me";
    default:
      return "invalid";
  }
}

/** Re-checks the summary fields the form consumes; the preview guarantees them, this refuses. */
function summaryIssues(summary: StravaSummary): StravaSummaryIssue[] {
  const issues: StravaSummaryIssue[] = [];

  if (!LOCAL_START.test(summary.start.local))
    issues.push({ field: "start", problem: "invalid_local" });

  if (!Number.isInteger(summary.start.utc_offset_s))
    issues.push({ field: "start", problem: "invalid_offset" });

  if (!Number.isInteger(summary.elapsed_s) || summary.elapsed_s <= 0)
    issues.push({ field: "elapsed_time", problem: "not_positive" });

  if (
    summary.distance_m !== null &&
    (!Number.isFinite(summary.distance_m) || summary.distance_m < 0)
  )
    issues.push({ field: "distance", problem: "invalid_distance" });

  if (summary.title.trim() === "") issues.push({ field: "name", problem: "empty" });

  return issues;
}

/**
 * start_date_local in Strava's date convention: the local wall clock labelled Z. Strava
 * documents the field as "the UTC version of the local start time": displaying it as UTC
 * shows the local clock. The confirmed offset is never added to or subtracted from it, so
 * the activity cannot drift by hours; the offset stays in the preview for its UTC display.
 */
function startDateLocal(summary: StravaSummary): string {
  return `${summary.start.local}:00Z`;
}

/** The allowlisted form, in reference order: name, sport, start, elapsed, distance, visibility. */
function activityForm(
  summary: StravaSummary,
  visibility: StravaVisibilityParameter | null,
  description: string | null,
): StravaActivityForm {
  const form: StravaActivityFieldEntry[] = [
    ["name", summary.title],
    ["sport_type", summary.sport],
    ["start_date_local", startDateLocal(summary)],
    ["elapsed_time", String(summary.elapsed_s)],
  ];

  if (summary.distance_m !== null) form.push(["distance", String(summary.distance_m)]);

  if (description !== null && description !== "") form.push(["description", description]);

  if (visibility !== null) form.push(["visibility", visibility]);

  return form;
}

/**
 * Turns one ready preview into the exact POST /activities form, or refuses. Needs the
 * user's explicit confirmation and an allowlisted visibility. It never retries and has
 * no fallback: a refusal produces no form at all, so a visibility cannot be weakened.
 */
export function prepareStravaActivityRequest(
  input: StravaActivityRequestInput,
): StravaActivityRequest {
  if (input.preview.status !== "ready") {
    const issues: StravaRequestIssue[] = [{ field: "preview", problem: input.preview.status }];

    if (!input.confirmed) issues.push({ field: "confirmed", problem: "not_confirmed" });

    return { status: "refused", issues };
  }

  const issues: StravaRequestIssue[] = [];

  if (!input.confirmed) issues.push({ field: "confirmed", problem: "not_confirmed" });

  issues.push(...summaryIssues(input.preview.summary));

  if (issues.length > 0) return { status: "refused", issues };

  const visibility = visibilityParameter(input.visibility);

  if (visibility === "invalid")
    return { status: "refused", issues: [{ field: "visibility", problem: "invalid" }] };

  const description = input.description ?? null;

  if (description !== null && description.length > 2000)
    return { status: "refused", issues: [{ field: "description", problem: "too_long" }] };

  return { status: "ready", form: activityForm(input.preview.summary, visibility, description) };
}

/** The application/x-www-form-urlencoded body of a form, in form order. */
export function encodeStravaActivityForm(form: StravaActivityForm): string {
  const params = new URLSearchParams();

  for (const [field, value] of form) params.append(field, value);

  return params.toString();
}
