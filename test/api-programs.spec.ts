import { describe, expect, it } from "vitest";
import { z } from "zod";

import type { ExerciseBody } from "./program-flow";
import { createProgram, customProgramBody, ProgramListSchema, ProgramSchema } from "./program-flow";
import { createTemplate } from "./template-flow";
import { ErrorCodeSchema, failure, send, userToken } from "./training-flow";

const IdSchema = z.object({ id: z.string() });

/** A one-workout program around one exercise entry. */
function one(exercise: Readonly<ExerciseBody>): string {
  return customProgramBody({
    workouts: [{ title: "A", exercises: [{ sets: 3, reps: 5, ...exercise }] }],
  });
}

async function ownExercise(token: string, kind: "strength" | "bike"): Promise<string> {
  const muscleGroup = kind === "strength" ? "back" : "cardio";
  const json = JSON.stringify({ name: "Eigene " + kind, muscle_group: muscleGroup, kind });
  const response = await send(token, "POST", "/api/exercises", json);

  return IdSchema.parse(await response.json()).id;
}

const BUILTIN_IDS = [
  "ganzkoerper-einsteiger-2",
  "ganzkoerper-einsteiger-1",
  "kurzhantel-ganzkoerper-2",
  "kurzhantel-ganzkoerper-1",
  "ganzkoerper-einsteiger-3",
  "kurzhantel-ganzkoerper-3",
  "oberkoerper-unterkoerper-4",
  "push-pull-beine-3",
  "push-pull-beine-6",
  "push-pull-curated-by-friends-5",
  "iron-basics-5x5-3",
  "barbell-foundations-3",
  "three-tiers-4",
  "power-and-pump-4",
  "golden-era-split-6",
  "baddie-split-3",
  "zuhause-ganzkoerper-1",
  "zuhause-ganzkoerper-2",
  "zuhause-ganzkoerper-3",
  "zuhause-band-2",
  "zuhause-band-3",
  "kettlebell-ganzkoerper-2",
];

describe("program list", () => {
  it("lists the built-in programs first, with German exercise names, then own ones", async () => {
    const token = await userToken("pg-list");
    const own = await createProgram(token);
    const response = await send(token, "GET", "/api/programs");
    const { programs } = ProgramListSchema.parse(await response.json());

    expect(programs).toMatchObject([...BUILTIN_IDS, own.id].map((id) => ({ id })));

    const [first] = programs;

    expect(first).toMatchObject({ builtin: true, sessions_per_week: 2, weeks: 8 });
    expect(first?.workouts[0]?.exercises[0]).toMatchObject({
      exercise_id: "barbell-squat",
      exercise_name_de: "Kniebeuge mit Langhantel",
      main: true,
      progression: { kind: "linear", increment_kg: 5 },
    });
  });
});

describe("program create", () => {
  it("creates from exercises with default rules", async () => {
    const token = await userToken("pg-create");
    const program = await createProgram(token);
    expect(program.workouts[0]?.exercises).toMatchObject([
      {
        progression: { kind: "linear", increment_kg: 5, deload_after: 3, deload_percent: 10 },
      },
      { progression: { kind: "none" }, reps: 1, duration_s: 300 },
    ]);
    expect(program.workouts[1]?.exercises[0]?.reps).toBe(8);
  });

  it("replays by client_request_id", async () => {
    const token = await userToken("pg-replay");
    const json = customProgramBody({ client_request_id: "p-1" });
    const created = await send(token, "POST", "/api/programs", json);
    const replay = await send(token, "POST", "/api/programs", json);

    expect([created.status, replay.status]).toEqual([201, 200]);
    expect(replay.headers.get("X-Idempotent-Replay")).toBe("true");
    expect(ProgramSchema.parse(await replay.json()).id).toBe(
      ProgramSchema.parse(await created.json()).id,
    );
  });

  it("copies a template with default rules: +5 for legs", async () => {
    const token = await userToken("pg-template");
    const template = await createTemplate(token, {});

    const json = customProgramBody({
      sessions_per_week: 2,
      workouts: [{ title: "Beine", template_id: template.id }],
    });

    const program = await createProgram(token, json);

    expect(program.workouts[0]?.exercises[0]).toMatchObject({
      exercise_id: "barbell-squat",
      sets: 2,
      reps: 8,
      progression: { kind: "linear", increment_kg: 5 },
    });
  });
});

describe("program create refusals", () => {
  it("refuses unknown and bike exercises", async () => {
    const token = await userToken("pg-refuse");
    const bikeId = await ownExercise(token, "bike");

    expect(await failure(token, "POST", "/api/programs", one({ exercise_id: "nope" }))).toEqual({
      status: 404,
      code: "not_found",
    });
    expect(await failure(token, "POST", "/api/programs", one({ exercise_id: bikeId }))).toEqual({
      status: 409,
      code: "conflict",
    });
  });

  it("refuses a deload week past the end and a rule on cardio", async () => {
    const token = await userToken("pg-refuse-400");
    const lateDeload = customProgramBody({ deload_week: 2 });

    const cardioRule = one({
      exercise_id: "rowing-machine",
      duration_s: 300,
      reps: 1,
      progression: { kind: "linear", increment_kg: 1, deload_after: 3, deload_percent: 10 },
    });

    for (const json of [lateDeload, cardioRule])
      // oxlint-disable-next-line no-await-in-loop -- two requests; order keeps the failure readable.
      expect(await failure(token, "POST", "/api/programs", json)).toEqual({
        status: 400,
        code: "validation",
      });
  });
});

describe("built-in and foreign programs", () => {
  it("refuses PATCH and DELETE on a built-in program", async () => {
    const token = await userToken("pg-builtin");
    const path = "/api/programs/" + String(BUILTIN_IDS[0]);

    expect((await failure(token, "PATCH", path, JSON.stringify({ title: "Meins" }))).status).toBe(
      409,
    );
    expect((await failure(token, "DELETE", path)).status).toBe(409);
  });

  it("hides other users' programs", async () => {
    const token = await userToken("pg-owner");
    const other = await userToken("pg-other");
    const path = "/api/programs/" + (await createProgram(token)).id;

    expect((await failure(other, "GET", path)).status).toBe(404);
    expect((await failure(other, "PATCH", path, JSON.stringify({ title: "X" }))).status).toBe(404);
    expect((await failure(other, "DELETE", path)).status).toBe(404);
  });
});

describe("own program changes", () => {
  it("patches an own program, replaces workouts, and deletes it", async () => {
    const token = await userToken("pg-patch");
    const path = "/api/programs/" + (await createProgram(token)).id;

    const json = JSON.stringify({
      title: "Neu",
      workouts: [
        { title: "Nur A", exercises: [{ exercise_id: "barbell-squat", sets: 5, reps: 5 }] },
      ],
    });

    const patched = ProgramSchema.parse(await (await send(token, "PATCH", path, json)).json());

    expect(patched).toMatchObject({ title: "Neu", workouts: [{ title: "Nur A" }] });
    expect((await failure(token, "PATCH", path, JSON.stringify({ deload_week: 3 }))).status).toBe(
      400,
    );
    expect((await send(token, "DELETE", path)).status).toBe(200);
    expect((await failure(token, "GET", path)).code).toBe("not_found");
  });

  it("keeps an own exercise that a program uses", async () => {
    const token = await userToken("pg-exercise");
    const id = await ownExercise(token, "strength");

    await createProgram(token, one({ exercise_id: id }));

    const deleted = await send(token, "DELETE", "/api/exercises/" + id);

    expect(deleted.status).toBe(409);
    expect(ErrorCodeSchema.parse(await deleted.json()).error.code).toBe("conflict");
  });
});
