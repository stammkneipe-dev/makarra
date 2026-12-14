import { describe, expect, it } from "vitest";
import { z } from "zod";
import { send, userToken } from "./training-flow";

const IdSchema = z.object({ id: z.string() });

type ExerciseBody = {
  readonly name: string;
  readonly measure?: "reps" | "time";
};

/** A chest exercise, so both entries share a primary muscle like the swap sheet's pairs. */
async function chestExercise(token: string, body: ExerciseBody): Promise<string> {
  const response = await send(
    token,
    "POST",
    "/api/exercises",
    JSON.stringify({
      kind: "strength",
      muscles: [{ muscle: "chest", role: "primary" }],
      ...body,
    }),
  );

  expect(response.status).toBe(201);

  return IdSchema.parse(await response.json()).id;
}

type LoggedSet = {
  readonly reps?: number;
  readonly weight_kg?: number;
  readonly duration_s?: number;
};

type LoggedEntry = {
  readonly exercise_id: string;
  readonly sets: readonly LoggedSet[];
  readonly superset?: number;
};

function entry(id: string): LoggedEntry {
  return { exercise_id: id, sets: [{ reps: 5, weight_kg: 40 }], superset: 1 };
}

function session(exercises: readonly Readonly<LoggedEntry>[]): string {
  return JSON.stringify({
    type: "strength",
    performed_on: "2026-12-02",
    exercises,
  });
}

/**
 * Issue #276: a mid-way swap leaves the done sets with the original exercise and the rest under the
 * new one, so one session carries both. The server must accept exactly that shape.
 */
describe("a session after a mid-way swap", () => {
  it("accepts done reps sets of the original and of the new exercise", async () => {
    const token = await userToken("swap-post-reps");
    const original = await chestExercise(token, { name: "Bankdrücken" });
    const replacement = await chestExercise(token, { name: "Schrägbank" });

    const body = session([
      { exercise_id: original, sets: [{ reps: 8, weight_kg: 60 }] },
      { exercise_id: replacement, sets: [{ reps: 8, weight_kg: 50 }] },
    ]);

    expect((await send(token, "POST", "/api/sessions", body)).status).toBe(201);
  });

  it("accepts done holds of the original and of the new time exercise", async () => {
    const token = await userToken("swap-post-time");
    const original = await chestExercise(token, { name: "Bankdrücken", measure: "time" });
    const replacement = await chestExercise(token, { name: "Schrägbank", measure: "time" });

    const body = session([
      { exercise_id: original, sets: [{ reps: 1, weight_kg: 60, duration_s: 30 }] },
      { exercise_id: replacement, sets: [{ reps: 1, weight_kg: 40, duration_s: 20 }] },
    ]);

    expect((await send(token, "POST", "/api/sessions", body)).status).toBe(201);
  });

  it("still refuses a hold for a reps exercise, the reason the swap checks the mode", async () => {
    const token = await userToken("swap-post-mismatch");
    const reps = await chestExercise(token, { name: "Wiederholung nach Tausch" });

    const body = session([
      { exercise_id: reps, sets: [{ reps: 1, weight_kg: 60, duration_s: 30 }] },
    ]);

    expect((await send(token, "POST", "/api/sessions", body)).status).toBe(400);
  });
});

describe("superset size", () => {
  it("takes four adjacent superset entries and refuses five, the old split's shape", async () => {
    const token = await userToken("swap-post-superset");
    const a = await chestExercise(token, { name: "Supersatz A" });
    const b = await chestExercise(token, { name: "Supersatz B" });
    expect(
      (
        await send(
          token,
          "POST",
          "/api/sessions",
          session([entry(a), entry(b), entry(a), entry(b)]),
        )
      ).status,
    ).toBe(201);
    expect(
      (
        await send(
          token,
          "POST",
          "/api/sessions",
          session([entry(a), entry(b), entry(a), entry(b), entry(a)]),
        )
      ).status,
    ).toBe(400);
  });
});
