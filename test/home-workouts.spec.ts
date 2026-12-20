import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import { estimatedMinutes, requiredEquipment } from "../src/domain/workout-catalog";
import { PlanSchema } from "./plan-flow";
import { ProgramListSchema, ProgramSchema } from "./program-flow";
import { send, userToken } from "./training-flow";

const BODYWEIGHT_PROGRAMS = [
  "zuhause-ganzkoerper-1",
  "zuhause-ganzkoerper-2",
  "zuhause-ganzkoerper-3",
];

const HOME_PROGRAMS = [
  ...BODYWEIGHT_PROGRAMS,
  "zuhause-band-2",
  "zuhause-band-3",
  "kettlebell-ganzkoerper-2",
];

const READY_IDS = [
  "zuhause-ganzkoerper-15",
  "zuhause-beine-po-15",
  "zuhause-oberkoerper-15",
  "zuhause-core-10",
  "zuhause-ganzkoerper-30",
  "zuhause-band-15",
  "zuhause-kettlebell-15",
];

const ReadyExerciseSchema = z.strictObject({
  id: z.string(),
  exercise_id: z.string(),
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
  exercise_display_name: z.string(),
  exercise_measure: z.enum(["reps", "time"]),
  exercise_equipment: z.string().nullable(),
  position: z.number(),
  sets: z.number(),
  reps: z.number(),
  rest_seconds: z.number(),
  duration_s: z.number().nullable(),
});

const ReadySchema = z.strictObject({
  id: z.string(),
  title: z.string(),
  description: z.string().nullable(),
  display_title: z.string(),
  display_description: z.string().nullable(),
  categories: z.array(z.string()),
  requires: z.array(z.string()),
  estimated_minutes: z.number(),
  exercises: z.array(ReadyExerciseSchema),
});

const ReadyListSchema = z.strictObject({ ready_workouts: z.array(ReadySchema) });

type Item = Readonly<{ id: string; equipment?: string; requires: readonly string[] }>;

function idsOf(items: readonly Item[]): string[] {
  const ids: string[] = [];

  for (const item of items) ids.push(item.id);

  return ids;
}

function withEquipment<T extends Readonly<{ equipment: string }>>(
  items: readonly T[],
  equipment: readonly string[],
): T[] {
  const kept: T[] = [];

  for (const item of items) if (equipment.includes(item.equipment)) kept.push(item);

  return kept;
}

async function programs(token: string, query = ""): Promise<z.infer<typeof ProgramSchema>[]> {
  const response = await send(token, "GET", "/api/programs" + query);

  return ProgramListSchema.parse(await response.json()).programs;
}

/** What an app from before ADR-037 decodes: it knows only gym and dumbbells. */
const OldProgramSchema = z.object({ id: z.string(), equipment: z.string() });

describe("workout catalog domain", () => {
  it("derives requires without bodyweight, unknown as other, canonical order", () => {
    expect(requiredEquipment(["bodyweight", "bodyweight"])).toEqual([]);
    expect(requiredEquipment(["kettlebell", "dumbbell", "bodyweight", null])).toEqual([
      "dumbbell",
      "kettlebell",
      "other",
    ]);
  });

  it("estimates minutes from sets, reps, holds and rest, rounded to five", () => {
    const entry = { sets: 3, reps: 10, rest_seconds: 30, duration_s: null };
    const hold = { sets: 2, reps: 1, rest_seconds: 30, duration_s: 30 };

    expect(estimatedMinutes([])).toBe(5);
    expect(estimatedMinutes([entry, entry, entry, entry, hold])).toBe(15);
  });
});

describe("home program list", () => {
  it("lists the home programs with categories and requires", async () => {
    const token = await userToken("home-list");
    const all = await programs(token);
    const home = withEquipment(all, ["home"]);

    expect(idsOf(home)).toEqual(HOME_PROGRAMS);

    const requires: string[][] = [];

    for (const program of home) {
      requires.push(program.requires);
      expect(program.categories).toEqual(["home"]);
      expect(program.title).toMatch(new RegExp(` ${program.sessions_per_week}×$`, "u"));
    }

    expect(requires).toEqual([[], [], [], ["band"], ["band"], ["kettlebell"]]);

    const [gym] = withEquipment(all, ["gym"]);

    expect(gym?.id).toBe("ganzkoerper-einsteiger-2");
    expect(gym?.categories).toEqual(["gym"]);
    expect(gym?.requires).toContain("barbell");
    expect(gym?.workouts[0]?.estimated_minutes).toBeGreaterThan(0);
  });

  it("filters programs by available equipment; empty means bodyweight only", async () => {
    const token = await userToken("home-filter");

    expect(idsOf(await programs(token, "?available="))).toEqual(BODYWEIGHT_PROGRAMS);
    expect(idsOf(await programs(token, "?available=band"))).toEqual([
      ...BODYWEIGHT_PROGRAMS,
      "zuhause-band-2",
      "zuhause-band-3",
    ]);

    expect(idsOf(await programs(token, "?available=dumbbell,kettlebell"))).toEqual([
      "kurzhantel-ganzkoerper-2",
      "kurzhantel-ganzkoerper-1",
      "kurzhantel-ganzkoerper-3",
      ...BODYWEIGHT_PROGRAMS,
      "kettlebell-ganzkoerper-2",
    ]);

    expect((await send(token, "GET", "/api/programs?available=spaceship")).status).toBe(400);
  });
});

describe("home programs and old clients", () => {
  it("keeps old clients working: every program they know is unchanged, home is the only new value", async () => {
    const token = await userToken("home-old-client");
    const response = await send(token, "GET", "/api/programs");
    const raw = z.object({ programs: z.array(OldProgramSchema) }).parse(await response.json());

    const known = raw.programs.filter((program) =>
      ["gym", "dumbbells"].includes(program.equipment),
    );

    expect(known).toHaveLength(16);
    expect(new Set(raw.programs.map((program) => program.equipment))).toEqual(
      new Set(["gym", "dumbbells", "home"]),
    );
  });
});

describe("home program start and content", () => {
  it("starts a home program", async () => {
    const token = await userToken("home-start");
    const body = JSON.stringify({ program_id: "zuhause-ganzkoerper-2" });

    expect((await send(token, "POST", "/api/program-runs", body)).status).toBe(201);

    const read = await send(token, "GET", "/api/programs/zuhause-ganzkoerper-2?locale=en");

    expect(ProgramSchema.parse(await read.json()).display_title).toBe("Home Full Body 2×");
  });

  it("uses only bodyweight, band and kettlebell, never null, and keeps every reference", async () => {
    const result = await env.DB.prepare(
      "SELECT DISTINCT e.equipment FROM program_exercises pe JOIN exercises e ON e.id = pe.exercise_id" +
        " JOIN program_workouts w ON w.id = pe.workout_id JOIN programs p ON p.id = w.program_id" +
        " WHERE p.equipment = 'home' UNION SELECT DISTINCT e.equipment FROM ready_workout_exercises re" +
        " JOIN exercises e ON e.id = re.exercise_id ORDER BY 1",
    ).all();

    expect(result.results).toEqual([
      { equipment: "band" },
      { equipment: "bodyweight" },
      { equipment: "kettlebell" },
    ]);
    expect((await env.DB.prepare("PRAGMA foreign_key_check").all()).results).toEqual([]);
  });
});

describe("ready workouts", () => {
  it("lists the short home workouts with categories, requires and minutes", async () => {
    const token = await userToken("ready-list");
    const response = await send(token, "GET", "/api/ready-workouts");
    const { ready_workouts: workouts } = ReadyListSchema.parse(await response.json());
    const minutes: number[] = [];
    const requires: string[][] = [];

    expect(idsOf(workouts)).toEqual(READY_IDS);

    for (const workout of workouts) {
      minutes.push(workout.estimated_minutes);
      requires.push(workout.requires);
      expect(workout.categories[0]).toBe("home");
    }

    expect(minutes).toEqual([15, 15, 15, 10, 30, 15, 15]);
    expect(requires).toEqual([[], [], [], [], [], ["band"], ["kettlebell"]]);

    const filtered = await send(token, "GET", "/api/ready-workouts?available=");

    expect(ReadyListSchema.parse(await filtered.json()).ready_workouts).toHaveLength(5);
  });

  it("reads one in English and answers 404 for an unknown id", async () => {
    const token = await userToken("ready-read");
    const response = await send(token, "GET", "/api/ready-workouts/zuhause-core-10?locale=en");
    const workout = ReadySchema.parse(await response.json());

    expect(workout.display_title).toBe("Core 10 min");
    expect(workout.exercises[2]).toMatchObject({
      exercise_id: "plank",
      exercise_measure: "time",
      duration_s: 30,
    });

    expect((await send(token, "GET", "/api/ready-workouts/nope")).status).toBe(404);
    expect((await send(token, "GET", "/api/ready-workouts")).status).toBe(200);
  });
});

describe("ready workout plans", () => {
  it("plans one as a normal plan, idempotently", async () => {
    const token = await userToken("ready-plan");
    const body = JSON.stringify({ planned_on: "2026-12-20", client_request_id: "r1" });
    const path = "/api/ready-workouts/zuhause-ganzkoerper-15/plan?locale=de";
    const created = await send(token, "POST", path, body);

    expect(created.status).toBe(201);

    const plan = PlanSchema.parse(await created.json());

    expect(plan).toMatchObject({ planned_on: "2026-12-20", title: "Zuhause Ganzkörper 15 min" });
    const planned: string[] = [];

    for (const exercise of plan.exercises) planned.push(exercise.exercise_id);

    expect(planned).toEqual([
      "bodyweight-squat",
      "incline-push-up",
      "butt-lift-bridge",
      "dead-bug",
      "plank",
    ]);
    expect(plan.exercises[4]?.sets[0]?.duration_s).toBe(30);

    const replay = await send(token, "POST", path, body);

    expect(replay.status).toBe(200);
    expect(replay.headers.get("X-Idempotent-Replay")).toBe("true");
    expect(PlanSchema.parse(await replay.json()).id).toBe(plan.id);

    const fresh = JSON.stringify({ planned_on: "2026-12-20" });
    const missing = await send(token, "POST", "/api/ready-workouts/nope/plan", fresh);

    expect(missing.status).toBe(404);
    expect((await send(token, "POST", path, "{}")).status).toBe(400);
  });

  it("needs a token", async () => {
    expect((await send("ft_" + "a".repeat(43), "GET", "/api/ready-workouts")).status).toBe(401);
  });
});
