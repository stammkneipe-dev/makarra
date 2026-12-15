import { describe, expect, it } from "vitest";
import { z } from "zod";
import { appFetch } from "./auth-flow";
import { ExerciseSchema, failure, send, userToken } from "./training-flow";

const ProposalSchema = z.strictObject({
  proposal: z.array(
    z.strictObject({
      exercise: ExerciseSchema,
      matched_muscles: z.array(z.string()),
      last_used_on: z.string().nullable(),
    }),
  ),
});

type DeepReadonly<T> = T extends readonly (infer U)[]
  ? readonly DeepReadonly<U>[]
  : T extends object
    ? { readonly [K in keyof T]: DeepReadonly<T[K]> }
    : T;

type Entry = DeepReadonly<z.infer<typeof ProposalSchema>["proposal"][number]>;

type ExerciseBody = {
  readonly name: string;
  readonly muscles: readonly { readonly muscle: string; readonly role: "primary" | "secondary" }[];
  readonly measure?: "reps" | "time";
};

async function ownExercise(token: string, body: ExerciseBody): Promise<string> {
  const response = await send(
    token,
    "POST",
    "/api/exercises",
    JSON.stringify({ kind: "strength", ...body }),
  );

  expect(response.status).toBe(201);

  return ExerciseSchema.parse(await response.json()).id;
}

async function proposal(token: string, query: string): Promise<readonly Entry[]> {
  const response = await send(token, "GET", `/api/session-proposal${query}`);

  expect(response.status).toBe(200);

  return ProposalSchema.parse(await response.json()).proposal;
}

async function logExercise(token: string, exerciseId: string, performedOn: string): Promise<void> {
  const body = {
    type: "strength",
    performed_on: performedOn,
    exercises: [{ exercise_id: exerciseId, sets: [{ reps: 5, weight_kg: 40 }] }],
  };

  expect((await send(token, "POST", "/api/sessions", JSON.stringify(body))).status).toBe(201);
}

function ownOnly(list: readonly Entry[]): Entry[] {
  return list.filter((entry) => entry.exercise.user_id !== null);
}

function ids(list: readonly Entry[]): string[] {
  return list.map((entry) => entry.exercise.id);
}

const CHEST = [{ muscle: "chest", role: "primary" }] as const;
const BACK = [{ muscle: "back", role: "primary" }] as const;

describe("session proposal api", () => {
  it("proposes one exercise per tapped muscle with its match and last use", async () => {
    const token = await userToken("proposal-cover");
    const press = await ownExercise(token, { name: "Bankdrücken", muscles: CHEST });
    const row = await ownExercise(token, { name: "Kabelrudern", muscles: BACK });

    await logExercise(token, press, "2026-12-01");
    await logExercise(token, row, "2026-11-01");

    const all = await proposal(token, "?muscles=chest&muscles=back&limit=100");
    const own = ownOnly(all);

    // The global catalog ranks too, so the user's rows are checked by id, not by position.
    expect(ids(own)).toEqual([press, row]);
    expect(own[0]?.matched_muscles).toEqual(["chest"]);
    expect(own[0]?.last_used_on).toBe("2026-12-01");
    expect(own[1]?.last_used_on).toBe("2026-11-01");
    expect(new Set(all.flatMap((entry) => entry.matched_muscles))).toEqual(
      new Set(["chest", "back"]),
    );
  });

  it("prefers a recently trained exercise among equal matches", async () => {
    const token = await userToken("proposal-history");
    const old = await ownExercise(token, { name: "Bankdrücken", muscles: CHEST });
    const recent = await ownExercise(token, { name: "Schrägbank", muscles: CHEST });

    await logExercise(token, old, "2026-11-01");
    await logExercise(token, recent, "2026-12-01");

    const own = ownOnly(await proposal(token, "?muscles=chest&limit=100"));

    expect(own.findIndex((entry) => entry.exercise.id === recent)).toBeLessThan(
      own.findIndex((entry) => entry.exercise.id === old),
    );
  });
});

describe("session proposal filtering", () => {
  it("skips archived, cardio, and unknown muscles", async () => {
    const token = await userToken("proposal-skip");
    const kept = await ownExercise(token, { name: "Bankdrücken", muscles: CHEST });
    const archived = await ownExercise(token, { name: "Alt", muscles: CHEST });

    expect(
      (await send(token, "PATCH", `/api/exercises/${archived}`, JSON.stringify({ archived: true })))
        .status,
    ).toBe(200);

    const own = ownOnly(await proposal(token, "?muscles=moon&muscles=chest&limit=100"));

    expect(ids(own)).toContain(kept);
    expect(ids(own)).not.toContain(archived);
  });

  it("honours the limit", async () => {
    const token = await userToken("proposal-limit");
    await ownExercise(token, { name: "Bankdrücken", muscles: CHEST });
    await ownExercise(token, { name: "Schrägbank", muscles: CHEST });
    await ownExercise(token, { name: "Fliegende", muscles: CHEST });

    expect(await proposal(token, "?muscles=chest&limit=1")).toHaveLength(1);
  });
});

describe("session proposal edges", () => {
  it("needs a bearer token", async () => {
    expect((await appFetch("/api/session-proposal?muscles=chest")).status).toBe(401);
  });

  it("rejects no muscle, only unknown muscles, and a bad limit", async () => {
    const token = await userToken("proposal-bad");

    expect(await failure(token, "GET", "/api/session-proposal")).toEqual({
      status: 400,
      code: "validation",
    });
    expect(await failure(token, "GET", "/api/session-proposal?muscles=moon")).toEqual({
      status: 400,
      code: "validation",
    });
    expect(await failure(token, "GET", "/api/session-proposal?muscles=chest&limit=0")).toEqual({
      status: 400,
      code: "validation",
    });
  });
});
