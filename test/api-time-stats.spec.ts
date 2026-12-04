import { describe, expect, it } from "vitest";

import { structured } from "./mcp-flow";
import { createOwn, patchOwn, statusOf } from "./own-exercise-flow";
import { getAt } from "./read-flow";
import {
  measureOf,
  OverviewHoldSchema,
  PLANK,
  plankSession,
  refusal,
  SearchMeasureSchema,
  sessionBody,
  TimeBestSchema,
  TimeSuggestionSchema,
  VolumeWeekSchema,
} from "./time-flow";
import { ExerciseSchema, send, userToken } from "./training-flow";

// Wednesday 2026-12-02 in Berlin.
const NOW = Date.UTC(2026, 11, 2, 12);

describe("time sets in the statistics", () => {
  it("takes the longest hold as personal best, heavier on a tie, without one-rep max", async () => {
    const token = await userToken("time-best");

    await plankSession(token, "2026-11-30", [
      { duration_s: 60 },
      { duration_s: 45, weight_kg: 10 },
    ]);
    await plankSession(token, "2026-12-01", [{ duration_s: 60, weight_kg: 5 }]);

    const response = await getAt(NOW, token, "/api/exercises/plank/personal-best");
    const best = TimeBestSchema.parse(await response.json());

    expect(best.best_duration).toMatchObject({ duration_s: 60, weight_kg: 5 });
    expect(best.best_epley).toBeNull();
  });

  it("suggests 5 s more per set at the same weight", async () => {
    const token = await userToken("time-progression");
    const sets = [{ duration_s: 30 }, { duration_s: 30, weight_kg: 5 }, { duration_s: 35 }];

    await plankSession(token, "2026-12-01", sets);

    const response = await getAt(NOW, token, "/api/exercises/plank/progression");

    expect(TimeSuggestionSchema.parse(await response.json()).suggestion).toEqual({
      kind: "repeat",
      sets: [
        { set_number: 1, reps: 1, weight_kg: 0, duration_s: 35 },
        { set_number: 2, reps: 1, weight_kg: 5, duration_s: 35 },
        { set_number: 3, reps: 1, weight_kg: 0, duration_s: 40 },
      ],
    });
  });
});

describe("time sets in volume and overview", () => {
  it("counts a time set as a hard set without tonnage", async () => {
    const token = await userToken("time-volume");

    await plankSession(token, "2026-12-01", [
      { duration_s: 30, weight_kg: 20 },
      { duration_s: 30 },
    ]);

    const response = await getAt(NOW, token, "/api/stats/muscles?weeks=1");
    const body = VolumeWeekSchema.parse(await response.json());

    expect(body.weeks.at(-1)?.muscles).toEqual([
      { muscle: "abs", sets: 2, direct_sets: 2, tonnage_kg: 0 },
    ]);
  });

  it("summarizes the longest hold in the progression overview", async () => {
    const token = await userToken("time-overview");

    await plankSession(token, "2026-12-01", [{ duration_s: 40 }, { duration_s: 50 }]);

    const response = await getAt(NOW, token, "/api/stats/progression");

    expect(OverviewHoldSchema.parse(await response.json()).exercises).toEqual([
      { last_best: { duration_s: 50 }, last_e1rm_kg: null },
    ]);
  });
});

describe("own time exercises", () => {
  it("switches the measure while the exercise is unused, then refuses with 409", async () => {
    const token = await userToken("time-own");

    const wall = await createOwn(token, {
      name: "Wandsitzen Studio",
      kind: "strength",
      muscle_group: "legs",
      measure: "time",
    });

    expect(wall.measure).toBe("time");
    expect((await patchOwn(token, wall.id, { measure: "reps" })).measure).toBe("reps");
    expect((await patchOwn(token, wall.id, { measure: "time" })).measure).toBe("time");

    const session = sessionBody([{ duration_s: 90 }], wall.id);

    expect((await send(token, "POST", "/api/sessions", session)).status).toBe(201);

    const patch = { measure: "reps" };

    expect(await statusOf(token, ["PATCH", "/api/exercises/" + wall.id, patch])).toBe(409);
  });

  it("refuses time on a cardio exercise and defaults to reps", async () => {
    const token = await userToken("time-own-cardio");
    const rower = JSON.stringify({ name: "Ruder Studio", kind: "cardio", measure: "time" });
    const curl = { name: "Curl Studio", kind: "strength", muscle_group: "arms" };

    expect(await refusal(token, "POST", "/api/exercises", rower)).toEqual({
      status: 400,
      path: "measure",
    });

    expect(ExerciseSchema.parse(await createOwn(token, curl)).measure).toBe("reps");
  });
});

describe("time sets over MCP", () => {
  it("creates a time exercise and finds plank as one", async () => {
    const token = await userToken("time-mcp-create");

    const args = JSON.stringify({
      name: "Hollow Hold Studio",
      kind: "strength",
      muscle_group: "core",
      measure: "time",
    });

    const created = ExerciseSchema.parse(await structured(token, "create_exercise", args));

    expect(created.measure).toBe("time");

    const query = JSON.stringify({ query: "plank", limit: 100 });
    const search = SearchMeasureSchema.parse(await structured(token, "search_exercises", query));

    expect(measureOf(search.exercises, PLANK)).toBe("time");
  });

  it("plans target seconds and reports the longest hold", async () => {
    const token = await userToken("time-mcp-plan");

    const args = JSON.stringify({
      planned_on: "2026-12-03",
      title: "Core",
      exercises: [{ exercise_id: PLANK, sets: [{ duration_s: 45 }] }],
    });

    const plan = await structured(token, "create_plan", args);

    expect(plan).toMatchObject({ exercises: [{ sets: [{ reps: 1, duration_s: 45 }] }] });

    await plankSession(token, "2026-12-01", [{ duration_s: 75 }]);

    const id = JSON.stringify({ exercise_id: PLANK });
    const best = TimeBestSchema.parse(await structured(token, "get_personal_best", id));

    expect(best.best_duration?.duration_s).toBe(75);
  });
});
