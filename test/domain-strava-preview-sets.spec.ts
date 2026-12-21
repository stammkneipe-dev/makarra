import { describe, expect, it } from "vitest";

import type { ExerciseKind, StrengthSession } from "../src/types";
import {
  exercise,
  keysOf,
  markersIn,
  preview,
  previewSetsOf,
  ready,
  setEntry,
  strengthSession,
  summaryOf,
} from "./strava-preview-flow";

const PRIVATE = "private-note-marker";

const SUMMARY_MARKERS = [
  PRIVATE,
  "request-marker",
  "session-1",
  "entry-1",
  "set-marker",
  "warmup-marker",
  "Bench Press",
  "bench",
  "failure",
  "rpe",
  "rir",
  "level",
  "kcal",
  "superset",
] as const;

const SET_MARKERS = [
  PRIVATE,
  "set-marker",
  "warmup-marker",
  "Bench Press",
  "failure",
  "rpe",
  "rir",
  "level",
  "set_number",
] as const;

const CATALOG = {
  bench: "strength",
  plank: "strength",
  rower: "cardio",
  spin: "bike",
} satisfies Readonly<Record<string, ExerciseKind>>;

function fullSession(): StrengthSession {
  return {
    ...strengthSession({ client_request_id: "request-marker", notes: PRIVATE }),
    exercises: [
      exercise({
        warmup_sets: [setEntry({ id: "warmup-marker", warmup: true, rpe: 3 })],
        sets: [
          setEntry({
            id: "set-marker",
            set_number: 7,
            level: 12,
            set_type: "failure",
            rpe: 9,
            rir: 1,
            distance_m: 300,
            duration_s: 40,
          }),
        ],
      }),
    ],
  };
}

describe("previewStravaExport privacy", () => {
  it("keeps the summary to the allowed fields even with filled source data", () => {
    const summary = summaryOf(preview(fullSession(), { elapsed_s: 2520 }));

    expect(keysOf(summary)).toEqual(["distance_m", "elapsed_s", "sport", "start", "title"]);
    expect(keysOf(summary.start)).toEqual(["local", "utc", "utc_offset_s"]);
    expect(markersIn(JSON.stringify(summary), SUMMARY_MARKERS)).toEqual([]);
  });

  it("leaves sets out unless the local set preview is enabled", () => {
    expect(ready(preview(fullSession(), { elapsed_s: 2520 })).sets).toBeNull();
  });

  it("keeps the set preview to the normalized fields", () => {
    const sets = previewSetsOf(
      preview(fullSession(), { elapsed_s: 2520, set_preview: { catalog: CATALOG } }),
    );

    expect(sets).toHaveLength(1);
    expect(keysOf(sets[0])).toEqual(["distance_m", "duration_s", "kind", "reps", "weight_kg"]);
    expect(markersIn(JSON.stringify(sets), SET_MARKERS)).toEqual([]);
  });
});

describe("previewStravaExport set preview", () => {
  it("omits reps on a 45 second hold but keeps its weight", () => {
    const session = {
      ...strengthSession(),
      exercises: [
        exercise({
          exercise_id: "plank",
          exercise_measure: "time",
          sets: [setEntry({ reps: 1, weight_kg: 0, duration_s: 45 })],
        }),
      ],
    };

    expect(
      previewSetsOf(preview(session, { elapsed_s: 2520, set_preview: { catalog: CATALOG } })),
    ).toEqual([{ kind: "time", reps: null, weight_kg: 0, duration_s: 45, distance_m: null }]);
  });

  it("omits reps and weight on cardio but keeps duration and distance", () => {
    const session = {
      ...strengthSession(),
      exercises: [
        exercise({
          exercise_id: "rower",
          sets: [setEntry({ reps: 1, weight_kg: 0, duration_s: 600, distance_m: 2000, level: 8 })],
        }),
      ],
    };

    expect(
      previewSetsOf(preview(session, { elapsed_s: 2520, set_preview: { catalog: CATALOG } })),
    ).toEqual([{ kind: "cardio", reps: null, weight_kg: null, duration_s: 600, distance_m: 2000 }]);
  });

  it("marks an exercise missing from the catalog as unknown and changes nothing", () => {
    const session = {
      ...strengthSession(),
      exercises: [
        exercise({ exercise_id: "mystery", sets: [setEntry({ reps: 5, weight_kg: 20 })] }),
      ],
    };

    expect(
      previewSetsOf(preview(session, { elapsed_s: 2520, set_preview: { catalog: CATALOG } })),
    ).toEqual([{ kind: "unknown", reps: 5, weight_kg: 20, duration_s: null, distance_m: null }]);
  });
});

describe("previewStravaExport set preview catalog", () => {
  it("marks a bike catalog entry inside a strength session as unknown", () => {
    const session = {
      ...strengthSession(),
      exercises: [exercise({ exercise_id: "spin" })],
    };

    const [first] = previewSetsOf(
      preview(session, { elapsed_s: 2520, set_preview: { catalog: CATALOG } }),
    );

    expect(first?.kind).toBe("unknown");
  });

  it("keeps work sets in stored order and drops warm-up sets", () => {
    const session = {
      ...strengthSession(),
      exercises: [
        exercise({
          warmup_sets: [setEntry({ id: "warmup", warmup: true })],
          sets: [
            setEntry({ id: "second", set_number: 2, reps: 10 }),
            setEntry({ id: "first", set_number: 1, reps: 8 }),
          ],
        }),
      ],
    };

    expect(
      previewSetsOf(preview(session, { elapsed_s: 2520, set_preview: { catalog: CATALOG } })),
    ).toMatchObject([{ reps: 10 }, { reps: 8 }]);
  });
});
