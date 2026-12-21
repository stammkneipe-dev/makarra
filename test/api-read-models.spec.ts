import { describe, expect, it } from "vitest";
import { z } from "zod";
import { ExportSchema, getAt, ProfileSchema, TrendSchema, weighIn, WeeksSchema } from "./read-flow";
import {
  createBike,
  createStrength,
  ExerciseSchema,
  failure,
  GLOBAL_EXERCISE_ID,
  send,
  SetSchema,
  userToken,
} from "./training-flow";

const HistorySchema = z.strictObject({
  exercise: ExerciseSchema,
  entries: z.array(
    z.strictObject({
      session_id: z.string(),
      performed_on: z.string(),
      warmup_sets: z.array(SetSchema),
      sets: z.array(SetSchema),
      e1rm: z
        .strictObject({
          e1rm_kg: z.number(),
          set_number: z.number(),
          reps: z.number(),
          weight_kg: z.number(),
        })
        .nullable(),
    }),
  ),
});

const SnapshotSchema = z.object({ weight_kg: z.number(), reps: z.number() }).nullable();

const PersonalBestSchema = z.strictObject({
  exercise_id: z.string(),
  best_weight: SnapshotSchema,
  best_reps: SnapshotSchema,
  best_epley: z.object({ epley_1rm: z.number() }).nullable(),
  best_duration: SnapshotSchema,
});

const ProgressionSchema = z.strictObject({
  exercise_id: z.string(),
  suggestion: z.object({ kind: z.string() }),
});

const EXERCISE_PATH = "/api/exercises/" + GLOBAL_EXERCISE_ID;

// 23:30 UTC on 2025-12-31 is already 2026-01-01 in Berlin.
const NEW_YEAR_BERLIN = Date.UTC(2025, 11, 31, 23, 30);

describe("exercise read models", () => {
  it("returns history newest first, the personal best, and the progression", async () => {
    const token = await userToken("rm-exercise");
    await createStrength(token, "2026-10-01");
    const latest = await createStrength(token, "2026-10-08");

    const history = await send(token, "GET", EXERCISE_PATH + "/history?limit=5");
    expect(history.status).toBe(200);
    const read = HistorySchema.parse(await history.json());
    expect(read.entries).toHaveLength(2);
    expect(read.entries[0]?.session_id).toBe(latest.id);
    expect(read.entries[0]?.sets.map((set) => set.weight_kg)).toEqual([60, 70]);
    expect(read.entries[0]?.e1rm).toEqual({ e1rm_kg: 84, set_number: 2, reps: 6, weight_kg: 70 });

    const best = await send(token, "GET", EXERCISE_PATH + "/personal-best");
    expect(best.status).toBe(200);
    expect(PersonalBestSchema.parse(await best.json()).best_weight?.weight_kg).toBe(70);

    const progression = await send(token, "GET", EXERCISE_PATH + "/progression");
    expect(progression.status).toBe(200);
    expect(ProgressionSchema.parse(await progression.json()).suggestion.kind).toBe("repeat");
  });

  it("answers 400 on history, personal-best, and progression of a bike exercise", async () => {
    const token = await userToken("rm-bike");
    const body = JSON.stringify({ name: "Ergometer", muscle_group: "cardio", kind: "bike" });
    const created = await send(token, "POST", "/api/exercises", body);
    const path = "/api/exercises/" + ExerciseSchema.parse(await created.json()).id;

    const outcomes = await Promise.all(
      ["/history", "/personal-best", "/progression"].map((read) =>
        failure(token, "GET", path + read),
      ),
    );

    expect(outcomes).toEqual(
      Array.from({ length: 3 }, () => ({ status: 400, code: "validation" })),
    );
  });

  it("answers 404 for an unknown exercise", async () => {
    const token = await userToken("rm-missing");
    expect(await failure(token, "GET", "/api/exercises/nope/history")).toEqual({
      status: 404,
      code: "not_found",
    });
  });
});

describe("weekly stats", () => {
  it("counts a week window that crosses the year boundary from Berlin today", async () => {
    const token = await userToken("rm-weeks");
    await createStrength(token, "2025-12-30");
    await createStrength(token, "2026-01-02");
    await createBike(token, "2026-01-04");
    await createBike(token, "2025-12-28");

    const response = await getAt(NEW_YEAR_BERLIN, token, "/api/stats/weeks?weeks=2");
    expect(response.status).toBe(200);
    const stats = WeeksSchema.parse(await response.json());
    expect(stats.target).toBe(2);
    expect(stats.weeks).toEqual([
      {
        week_start: "2025-12-22",
        week_end: "2025-12-28",
        strength_sessions: 0,
        bike_sessions: 1,
        swim_sessions: 0,
        swim_minutes: 0,
        swim_distance_m: 0,
        met_target: false,
      },
      {
        week_start: "2025-12-29",
        week_end: "2026-01-04",
        strength_sessions: 2,
        bike_sessions: 1,
        swim_sessions: 0,
        swim_minutes: 0,
        swim_distance_m: 0,
        met_target: true,
      },
    ]);
  });
});

describe("weekly stats: training days and milestones", () => {
  it("sends the window's training days and milestones", async () => {
    const token = await userToken("rm-heatmap");
    await createStrength(token, "2025-12-30");
    await createBike(token, "2026-01-04");

    const response = await getAt(NEW_YEAR_BERLIN, token, "/api/stats/weeks?weeks=2");
    expect(response.status).toBe(200);
    const stats = WeeksSchema.parse(await response.json());
    expect(
      stats.days.map((day) => [
        day.performed_on,
        day.sessions,
        day.strength_sessions,
        day.bike_sessions,
        day.level,
      ]),
    ).toEqual([
      ["2025-12-30", 1, 1, 0, 1],
      ["2026-01-04", 1, 0, 1, 1],
    ]);
    expect(stats.days.every((day) => day.swim_sessions === 0)).toBe(true);
    expect(stats.days.every((day) => day.distance_m === 0)).toBe(true);
    expect(stats.milestones.filter((step) => step.achieved)).toEqual([]);
    expect(stats.milestones.find((step) => step.id === "sessions-10")).toMatchObject({
      value: 2,
      achieved: false,
    });
  });

  it("lets a target query override the profile target for one response", async () => {
    const token = await userToken("rm-target");
    await createStrength(token, "2026-01-01");

    const response = await getAt(NEW_YEAR_BERLIN, token, "/api/stats/weeks?target=1");
    const stats = WeeksSchema.parse(await response.json());
    expect(stats.weeks).toHaveLength(8);
    expect(stats.weeks.at(-1)).toMatchObject({ strength_sessions: 1, met_target: true });
    expect((await getAt(NEW_YEAR_BERLIN, token, "/api/stats/weeks?weeks=53")).status).toBe(400);
  });
});

describe("bodyweight trend", () => {
  it("reports the window ending on Berlin today with deltas and slope", async () => {
    const token = await userToken("rm-trend");
    await weighIn(token, "2026-05-20", 82);
    await weighIn(token, "2026-06-01", 80.5);
    await weighIn(token, "2026-06-04", 80);
    await weighIn(token, "2026-06-08", 79.5);
    await weighIn(token, "2026-06-11", 79);

    const response = await getAt(Date.UTC(2026, 5, 11, 12), token, "/api/bodyweight/trend?weeks=2");
    expect(response.status).toBe(200);
    const trend = TrendSchema.parse(await response.json());
    expect(trend).toMatchObject({ from: "2026-05-29", to: "2026-06-11", delta_kg: -0.5 });
    expect(trend.points).toHaveLength(4);
    expect(trend.window_delta_kg).toBe(-1.5);
    expect(trend.slope_kg_per_week).toBe(-1.026);
  });
});

describe("profile", () => {
  it("reads the defaults, patches the settings, and folds in the latest weigh-in", async () => {
    const token = await userToken("rm-profile");
    const read = await send(token, "GET", "/api/profile");
    expect(read.status).toBe(200);
    const exported = await send(token, "GET", "/api/export");
    expect(exported.status).toBe(200);
    const { user } = ExportSchema.parse(await exported.json());
    expect(ProfileSchema.parse(await read.json())).toEqual({
      id: user.id,
      display_name: "rm-profile",
      height_cm: null,
      weekly_strength_target: 2,
      bar_weight_kg: 20,
      enabled_plates_kg: [25, 20, 15, 10, 5, 2.5, 1.25],
      plate_colors: {},
      limited_joints: [],
      latest_bodyweight: null,
    });

    await weighIn(token, "2026-11-01", 81.2);
    const patch = JSON.stringify({ height_cm: 182, weekly_strength_target: 4 });
    const patched = await send(token, "PATCH", "/api/profile", patch);
    expect(patched.status).toBe(200);
    expect(ProfileSchema.parse(await patched.json())).toMatchObject({
      id: user.id,
      display_name: "rm-profile",
      height_cm: 182,
      weekly_strength_target: 4,
      latest_bodyweight: { measured_on: "2026-11-01", weight_kg: 81.2 },
    });

    const invalid = JSON.stringify({ weekly_strength_target: 15 });
    expect(await failure(token, "PATCH", "/api/profile", invalid)).toEqual({
      status: 400,
      code: "validation",
    });
  });
});
