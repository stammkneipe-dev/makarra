import type { Plan, Session } from "../types";
import { previewSets } from "./strava-set-preview";
import type { SetPreviewEntry, SetPreviewRequest } from "./strava-set-preview";

export type { SetPreviewEntry, SetPreviewRequest } from "./strava-set-preview";

/** A read-only view of stored JSON: the preview only reads and keeps no mutable reference. */
type DeepReadonly<T> = T extends readonly (infer U)[]
  ? readonly DeepReadonly<U>[]
  : T extends object
    ? { readonly [K in keyof T]: DeepReadonly<T[K]> }
    : T;

/** Strava sport type of a summary; the provider adapter sends it in S2. */
export type StravaSport = "Ride" | "Swim" | "WeightTraining";

/** A start the user confirmed: the wall clock at the place of training plus its UTC offset. */
export type ConfirmedStart = {
  /** Local wall clock, YYYY-MM-DDTHH:MM. */
  readonly local: string;
  /** Seconds east of UTC; null while the dialog has not chosen one. */
  readonly utc_offset_s: number | null;
};

/** The confirmed start in the forms a later activity needs. */
export type PreviewStart = {
  readonly local: string;
  readonly utc_offset_s: number;
  /** The same instant in UTC, ISO 8601 with Z. */
  readonly utc: string;
};

/** What an approved summary may carry: type, neutral title, start, offset, duration, distance. */
export type StravaSummary = {
  readonly sport: StravaSport;
  /** Fixed neutral label, never text from a session or plan. */
  readonly title: string;
  readonly start: PreviewStart;
  readonly elapsed_s: number;
  readonly distance_m: number | null;
};

/** Fields the caller still has to supply before a summary can be approved. */
export type MissingField = "start" | "elapsed_s";

/** Why a supplied value cannot be previewed; the caller resolves it, never this function. */
export type PreviewIssue =
  | { readonly field: "source"; readonly problem: "planned_only" }
  | {
      readonly field: "start";
      readonly problem:
        | "invalid_datetime"
        | "missing_offset"
        | "invalid_offset"
        | "not_performed_on";
    }
  | { readonly field: "elapsed_s"; readonly problem: "not_positive" }
  | { readonly field: "distance"; readonly problem: "invalid_distance" };

export type StravaPreviewInput = {
  /** A recorded session; a plan is only planning and never exports. */
  readonly source: DeepReadonly<Session> | DeepReadonly<Plan>;
  readonly start: ConfirmedStart | null;
  /** Confirmed total seconds including pauses; null takes the recorded duration of bike or swim. */
  readonly elapsed_s: number | null;
  /** Enables the optional local set preview; null leaves sets out. */
  readonly set_preview: SetPreviewRequest | null;
};

export type StravaPreview =
  | { readonly status: "incomplete"; readonly missing: readonly MissingField[] }
  | { readonly status: "invalid"; readonly issues: readonly PreviewIssue[] }
  | {
      readonly status: "ready";
      readonly summary: StravaSummary;
      /** Work sets in stored order when the preview was enabled; null otherwise. */
      readonly sets: readonly SetPreviewEntry[] | null;
    };

const SPORT_OF: Readonly<Record<Session["type"], StravaSport>> = {
  bike: "Ride",
  strength: "WeightTraining",
  swim: "Swim",
};

const NEUTRAL_TITLE: Readonly<Record<StravaSport, string>> = {
  Ride: "Rad",
  Swim: "Schwimmen",
  WeightTraining: "Krafttraining",
};

const LOCAL_START = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/u;
const MIN_OFFSET_S = -12 * 3600;
const MAX_OFFSET_S = 14 * 3600;

type StartCheck =
  | { readonly ok: true; readonly start: PreviewStart }
  | { readonly ok: false; readonly issue: PreviewIssue };

function refuseStart(
  problem: "invalid_datetime" | "missing_offset" | "invalid_offset",
): StartCheck {
  return { ok: false, issue: { field: "start", problem } };
}

/** Validates the confirmed wall clock and offset and derives the UTC instant, without guessing. */
function checkStart(local: string, offsetS: number | null): StartCheck {
  if (offsetS === null) return refuseStart("missing_offset");

  if (!Number.isInteger(offsetS) || offsetS < MIN_OFFSET_S || offsetS > MAX_OFFSET_S)
    return refuseStart("invalid_offset");

  const parts = LOCAL_START.exec(local);

  if (parts === null) return refuseStart("invalid_datetime");

  const [, yearText, monthText, dayText, hourText, minuteText] = parts;
  const year = Number(yearText);
  const month = Number(monthText);
  const day = Number(dayText);
  const hour = Number(hourText);
  const minute = Number(minuteText);
  const wallMs = Date.UTC(year, month - 1, day, hour, minute);
  const wall = new Date(wallMs);

  // Date.UTC normalizes impossible parts, so only a value that survives the round trip is real.
  if (
    wall.getUTCFullYear() !== year ||
    wall.getUTCMonth() !== month - 1 ||
    wall.getUTCDate() !== day ||
    wall.getUTCHours() !== hour ||
    wall.getUTCMinutes() !== minute
  )
    return refuseStart("invalid_datetime");

  return {
    ok: true,
    start: { local, utc_offset_s: offsetS, utc: new Date(wallMs - offsetS * 1000).toISOString() },
  };
}

function isPositiveSeconds(value: number): boolean {
  return Number.isInteger(value) && value > 0;
}

type DistanceCheck = { readonly invalid: boolean; readonly meters: number | null };

/** Converts the recorded distance; null stays absent and a corrupt value is an issue. */
function checkDistance(session: DeepReadonly<Session>): DistanceCheck {
  if (session.type === "bike") {
    const km = session.distance_km;

    if (km === null) return { invalid: false, meters: null };

    if (!Number.isFinite(km) || km < 0) return { invalid: true, meters: null };

    return { invalid: false, meters: Math.round(km * 1000) };
  }

  if (session.type === "swim") {
    const meters = session.distance_m;

    if (meters === null) return { invalid: false, meters: null };

    if (!Number.isInteger(meters) || meters < 0) return { invalid: true, meters: null };

    return { invalid: false, meters };
  }

  return { invalid: false, meters: null };
}

function isSession(
  source: DeepReadonly<Session> | DeepReadonly<Plan>,
): source is DeepReadonly<Session> {
  return "type" in source;
}

type StartInput = {
  readonly start: PreviewStart | null;
  readonly missing: boolean;
  readonly issue: PreviewIssue | null;
};

/** A confirmed start or the reason it cannot be used; nothing is filled in from other fields. */
function checkStartInput(confirmed: ConfirmedStart | null, performedOn: string): StartInput {
  if (confirmed === null) return { start: null, missing: true, issue: null };

  const checked = checkStart(confirmed.local, confirmed.utc_offset_s);

  if (checked.ok) {
    if (checked.start.local.slice(0, 10) !== performedOn)
      return {
        start: null,
        missing: false,
        issue: { field: "start", problem: "not_performed_on" },
      };

    return { start: checked.start, missing: false, issue: null };
  }

  return { start: null, missing: false, issue: checked.issue };
}

type ElapsedInput = {
  readonly seconds: number | null;
  readonly missing: boolean;
  readonly issue: PreviewIssue | null;
};

/** Confirmed seconds win; bike and swim otherwise offer their recorded duration as the proposal. */
function checkElapsedInput(session: DeepReadonly<Session>, confirmed: number | null): ElapsedInput {
  if (confirmed !== null) {
    if (isPositiveSeconds(confirmed)) return { seconds: confirmed, missing: false, issue: null };

    return {
      seconds: null,
      missing: false,
      issue: { field: "elapsed_s", problem: "not_positive" },
    };
  }

  if (session.type === "strength") return { seconds: null, missing: true, issue: null };

  const converted = Math.round(session.duration_min * 60);

  if (isPositiveSeconds(converted)) return { seconds: converted, missing: false, issue: null };

  return { seconds: null, missing: false, issue: { field: "elapsed_s", problem: "not_positive" } };
}

/**
 * Local Strava preview of one recorded session: an approved summary or the missing or invalid
 * values that block it. A plan is planning, not a performed unit, and is refused.
 */
export function previewStravaExport(input: StravaPreviewInput): StravaPreview {
  const { source } = input;

  if (!isSession(source))
    return { status: "invalid", issues: [{ field: "source", problem: "planned_only" }] };

  const start = checkStartInput(input.start, source.performed_on);
  const elapsed = checkElapsedInput(source, input.elapsed_s);
  const distance = checkDistance(source);
  const issues: PreviewIssue[] = [];
  const missing: MissingField[] = [];

  if (start.issue !== null) issues.push(start.issue);

  if (elapsed.issue !== null) issues.push(elapsed.issue);

  if (distance.invalid) issues.push({ field: "distance", problem: "invalid_distance" });

  if (start.missing) missing.push("start");

  if (elapsed.missing) missing.push("elapsed_s");

  if (issues.length > 0) return { status: "invalid", issues };

  if (start.start === null || elapsed.seconds === null) return { status: "incomplete", missing };

  const sport = SPORT_OF[source.type];

  return {
    status: "ready",
    summary: {
      sport,
      title: NEUTRAL_TITLE[sport],
      start: start.start,
      elapsed_s: elapsed.seconds,
      distance_m: distance.meters,
    },
    sets:
      input.set_preview === null
        ? null
        : previewSets(
            source.type === "strength" ? source.exercises : [],
            input.set_preview.catalog,
          ),
  };
}
