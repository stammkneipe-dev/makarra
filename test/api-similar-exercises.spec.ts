import { describe, expect, it } from "vitest";
import { z } from "zod";
import { ExerciseSchema, failure, send, userToken } from "./training-flow";

const SuggestionSchema = ExerciseSchema.extend({
  shared_secondary: z.number().int().min(0),
  last_used_on: z.string().nullable(),
  equipment_available: z.boolean(),
});

const SuggestionsSchema = z.strictObject({ suggestions: z.array(SuggestionSchema) });

type RawSuggestion = z.infer<typeof SuggestionSchema>;

/** The API row with its nested arrays readonly, so helpers take it without widening. */
type Suggestion = Readonly<
  Omit<RawSuggestion, "instructions" | "instructions_de" | "display_instructions" | "muscles"> & {
    instructions: readonly string[];
    instructions_de: readonly string[];
    display_instructions: readonly string[];
    muscles: readonly Readonly<{ muscle: string; role: "primary" | "secondary" }>[];
  }
>;

type MuscleEntry = { readonly muscle: string; readonly role: "primary" | "secondary" };

type ExerciseBody = {
  readonly name: string;
  readonly muscles: readonly MuscleEntry[];
  readonly measure?: "reps" | "time";
  readonly equipment?:
    | "barbell"
    | "dumbbell"
    | "kettlebell"
    | "cable"
    | "machine"
    | "bodyweight"
    | "band"
    | "other";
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

async function suggestions(token: string, id: string, query = ""): Promise<readonly Suggestion[]> {
  const response = await send(token, "GET", `/api/exercises/${id}/similar${query}`);

  expect(response.status).toBe(200);

  return SuggestionsSchema.parse(await response.json()).suggestions;
}

async function logExercise(token: string, exerciseId: string, performedOn: string): Promise<void> {
  const body = {
    type: "strength",
    performed_on: performedOn,
    exercises: [{ exercise_id: exerciseId, sets: [{ reps: 5, weight_kg: 40 }] }],
  };

  expect((await send(token, "POST", "/api/sessions", JSON.stringify(body))).status).toBe(201);
}

function ownOnly(list: readonly Suggestion[]): Suggestion[] {
  const own: Suggestion[] = [];

  for (const entry of list) if (entry.user_id !== null) own.push(entry);

  return own;
}

function ids(list: readonly Suggestion[]): string[] {
  const out: string[] = [];

  for (const entry of list) out.push(entry.id);

  return out;
}

const CHEST: readonly MuscleEntry[] = [
  { muscle: "chest", role: "primary" },
  { muscle: "triceps", role: "secondary" },
];

const CHEST_AND_SHOULDERS: readonly MuscleEntry[] = [
  ...CHEST,
  { muscle: "shoulders", role: "secondary" },
];

/** A chest catalog with one two-secondary exercise, two one-secondary, one none, and noise. */
async function chestCatalog(
  token: string,
): Promise<{ current: string; fly: string; press: string; dip: string }> {
  const current = await ownExercise(token, { name: "Bankdrücken", muscles: CHEST_AND_SHOULDERS });

  const fly = await ownExercise(token, {
    name: "Fliegende",
    muscles: [{ muscle: "chest", role: "primary" }],
  });

  const press = await ownExercise(token, { name: "Schrägbank", muscles: CHEST });
  const dip = await ownExercise(token, { name: "Dips", muscles: CHEST_AND_SHOULDERS });

  await ownExercise(token, {
    name: "Kabelrudern",
    muscles: [{ muscle: "back", role: "primary" }],
  });
  await ownExercise(token, {
    name: "Liegestütz halten",
    muscles: [{ muscle: "chest", role: "primary" }],
    measure: "time",
  });

  return { current, fly, press, dip };
}

describe("similar exercises api", () => {
  it("ranks the same primary muscle by shared secondary muscles", async () => {
    const token = await userToken("similar-rank");
    const { current, fly, press, dip } = await chestCatalog(token);

    const ranked = ownOnly(await suggestions(token, current, "?limit=100"));

    // Dip shares both secondaries, the others one; a time exercise and another muscle group stay out.
    expect(ids(ranked)).toEqual([dip, press, fly]);
    expect(ranked.map((entry) => entry.shared_secondary).slice(0, 3)).toEqual([2, 1, 0]);
    expect(ranked.find((entry) => entry.id === dip)?.display_name).toBe("Dips");
  });

  it("puts used exercises before unused ones, the most recent first", async () => {
    const token = await userToken("similar-history");
    const current = await ownExercise(token, { name: "Bankdrücken", muscles: CHEST });
    const first = await ownExercise(token, { name: "Schrägbank", muscles: CHEST });
    const second = await ownExercise(token, { name: "Bankdrücken eng", muscles: CHEST });
    await ownExercise(token, { name: "Kurzhantel Presse", muscles: CHEST });

    await logExercise(token, first, "2026-11-01");
    await logExercise(token, second, "2026-12-01");

    const ranked = ownOnly(await suggestions(token, current, "?limit=100"));

    expect(ids(ranked).slice(0, 2)).toEqual([second, first]);
    expect(ranked[2]?.last_used_on).toBeNull();
    expect(ranked.map((entry) => entry.last_used_on).slice(0, 3)).toEqual([
      "2026-12-01",
      "2026-11-01",
      null,
    ]);
  });
});

describe("similar exercises equipment", () => {
  it("puts the active gym's equipment first and flags the rest", async () => {
    const token = await userToken("similar-gym");
    const current = await ownExercise(token, { name: "Bankdrücken", muscles: CHEST });

    const bar = await ownExercise(token, {
      name: "A Langhantel",
      muscles: CHEST,
      equipment: "barbell",
    });

    const bell = await ownExercise(token, {
      name: "Z Kurzhantel",
      muscles: CHEST,
      equipment: "dumbbell",
    });

    const gym = await send(
      token,
      "POST",
      "/api/gyms",
      JSON.stringify({ name: "Home", equipment: ["dumbbell"] }),
    );

    expect(gym.status).toBe(201);

    const ranked = ownOnly(await suggestions(token, current, "?limit=100"));

    // Without the gym the barbell would come first by name; only availability moves it back.
    expect(ids(ranked).slice(0, 2)).toEqual([bell, bar]);
    expect(ranked.map((entry) => entry.equipment_available).slice(0, 2)).toEqual([true, false]);
  });
});

describe("similar exercises without a gym", () => {
  it("ranks nothing down without an active gym", async () => {
    const token = await userToken("similar-no-gym");
    const current = await ownExercise(token, { name: "Bankdrücken", muscles: CHEST });

    const bar = await ownExercise(token, {
      name: "A Langhantel",
      muscles: CHEST,
      equipment: "barbell",
    });

    const bell = await ownExercise(token, {
      name: "Z Kurzhantel",
      muscles: CHEST,
      equipment: "dumbbell",
    });

    const ranked = ownOnly(await suggestions(token, current, "?limit=100"));

    expect(ids(ranked).slice(0, 2)).toEqual([bar, bell]);
    expect(ranked.map((entry) => entry.equipment_available).slice(0, 2)).toEqual([true, true]);
  });
});

describe("similar exercises edges", () => {
  it("limits the list, leaves archived out, and answers 404 for an unknown id", async () => {
    const token = await userToken("similar-limit");
    const current = await ownExercise(token, { name: "Bankdrücken", muscles: CHEST });
    await ownExercise(token, { name: "Schrägbank", muscles: CHEST });
    const archived = await ownExercise(token, { name: "Alt", muscles: CHEST });

    const archive = await send(
      token,
      "PATCH",
      "/api/exercises/" + archived,
      JSON.stringify({ archived: true }),
    );

    expect(archive.status).toBe(200);

    const all = await suggestions(token, current);

    expect(ids(all)).not.toContain(archived);
    expect(all.length).toBeGreaterThan(1);
    expect((await suggestions(token, current, "?limit=1")).length).toBe(1);
    expect(await failure(token, "GET", "/api/exercises/nope/similar")).toEqual({
      status: 404,
      code: "not_found",
    });
  });
});
