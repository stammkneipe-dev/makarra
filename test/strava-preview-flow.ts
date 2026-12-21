import type {
  BikeSession,
  ExerciseMeasure,
  Plan,
  SessionExercise,
  SetEntry,
  StrengthSession,
  SwimSession,
} from "../src/types";
import type {
  ConfirmedStart,
  PreviewStart,
  SetPreviewEntry,
  SetPreviewRequest,
  StravaPreview,
  StravaPreviewInput,
  StravaSummary,
} from "../src/domain/strava-preview";
import { previewStravaExport } from "../src/domain/strava-preview";

export const START: ConfirmedStart = { local: "2026-12-21T18:30", utc_offset_s: 3600 };

export function setEntry(overrides: Readonly<Partial<SetEntry>> = {}): SetEntry {
  return {
    id: "set-1",
    set_number: 1,
    reps: 8,
    weight_kg: 60,
    duration_s: null,
    distance_m: null,
    level: null,
    warmup: false,
    set_type: "normal",
    rpe: null,
    rir: null,
    ...overrides,
  };
}

type ExerciseExtras = {
  readonly exercise_id?: string;
  readonly exercise_measure?: ExerciseMeasure;
  readonly sets?: readonly Readonly<SetEntry>[];
  readonly warmup_sets?: readonly Readonly<SetEntry>[];
};

export function exercise(extras: ExerciseExtras = {}): SessionExercise {
  return {
    id: "entry-1",
    exercise_id: extras.exercise_id ?? "bench",
    exercise_name: "Bench Press",
    exercise_name_de: "Bankdruecken",
    exercise_display_name: "Bench Press",
    exercise_measure: extras.exercise_measure ?? "reps",
    exercise_equipment: "barbell",
    position: 1,
    notes: null,
    superset: null,
    warmup_sets: [...(extras.warmup_sets ?? [])],
    sets: [...(extras.sets ?? [setEntry()])],
  };
}

function sessionBase() {
  return {
    client_request_id: null,
    notes: null,
    created_at: "2026-12-21T17:35:00.000Z",
    updated_at: "2026-12-21T17:35:00.000Z",
  };
}

type StrengthExtras = {
  readonly performed_on?: string;
  readonly notes?: string | null;
  readonly client_request_id?: string | null;
};

export function strengthSession(extras: StrengthExtras = {}): StrengthSession {
  return {
    ...sessionBase(),
    id: "session-1",
    client_request_id: extras.client_request_id ?? null,
    performed_on: extras.performed_on ?? "2026-12-21",
    notes: extras.notes ?? null,
    type: "strength",
    exercises: [exercise()],
  };
}

type BikeExtras = {
  readonly performed_on?: string;
  readonly duration_min?: number;
  readonly distance_km?: number | null;
};

export function bikeSession(extras: BikeExtras = {}): BikeSession {
  return {
    ...sessionBase(),
    id: "session-bike",
    performed_on: extras.performed_on ?? "2026-12-21",
    type: "bike",
    duration_min: extras.duration_min ?? 92,
    distance_km: "distance_km" in extras ? (extras.distance_km ?? null) : 45.2,
    kcal: null,
  };
}

type SwimExtras = {
  readonly performed_on?: string;
  readonly duration_min?: number;
  readonly distance_m?: number | null;
};

export function swimSession(extras: SwimExtras = {}): SwimSession {
  return {
    ...sessionBase(),
    id: "session-swim",
    performed_on: extras.performed_on ?? "2026-12-21",
    type: "swim",
    duration_min: extras.duration_min ?? 38,
    distance_m: "distance_m" in extras ? (extras.distance_m ?? null) : 1500,
    pool_length_m: 25,
    kcal: null,
  };
}

export function plannedEntry(): Plan {
  return {
    id: "plan-1",
    client_request_id: null,
    planned_on: "2026-12-21",
    title: "Push",
    notes: null,
    status: "planned",
    session_id: null,
    exercises: [],
    created_at: "2026-12-21T08:00:00.000Z",
    updated_at: "2026-12-21T08:00:00.000Z",
    program_run_id: null,
    program_session: null,
    origin: { kind: "manual", origin_on: "2026-12-21", origin_weekday: 1, moved: false },
    started_at: null,
    cancelled_at: null,
    edited_at: null,
  };
}

type PreviewExtras = {
  readonly start: ConfirmedStart | null;
  readonly elapsed_s: number | null;
  readonly set_preview: SetPreviewRequest | null;
};

const DEFAULT_PREVIEW: PreviewExtras = { start: START, elapsed_s: null, set_preview: null };

export function preview(
  source: StravaPreviewInput["source"],
  extras: Readonly<Partial<PreviewExtras>> = {},
): StravaPreview {
  return previewStravaExport({ source, ...DEFAULT_PREVIEW, ...extras });
}

export type Ready = Extract<StravaPreview, { status: "ready" }>;

export function ready(result: StravaPreview): Ready {
  if (result.status === "ready") return result;

  throw new Error("expected a ready preview, got " + result.status);
}

export function summaryOf(result: StravaPreview): StravaSummary {
  return ready(result).summary;
}

export function previewSetsOf(result: StravaPreview): readonly SetPreviewEntry[] {
  const sets = ready(result).sets;

  if (sets === null) throw new Error("expected the set preview to be enabled");

  return sets;
}

type PreviewObject = Readonly<StravaSummary> | Readonly<PreviewStart> | Readonly<SetPreviewEntry>;

export function keysOf(value: PreviewObject | undefined): string[] {
  return value === undefined ? [] : Object.keys(value).toSorted();
}

export function markersIn(text: string, markers: readonly string[]): string[] {
  const found: string[] = [];

  for (const marker of markers) if (text.includes(marker)) found.push(marker);

  return found;
}
