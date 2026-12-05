import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import type { z } from "zod";

import { appFetch } from "./auth-flow";
import { createPlan, PlanSchema } from "./plan-flow";
import { ProgramSchema } from "./program-flow";
import { createStrength, GLOBAL_EXERCISE_ID, StrengthSchema, userToken } from "./training-flow";

const NAMES = {
  en: "Barbell Squat",
  de: "Kniebeuge mit Langhantel",
  es: "Sentadilla con barra",
} as const;

const LANGUAGES = ["en-US,en", "de-DE,de", "es-MX,es", "fr"] as const;

const EXPECTED = [NAMES.en, NAMES.de, NAMES.es, NAMES.en];

/** The first built-in program; its first workout opens with the barbell squat (api-programs.spec). */
const PROGRAM_ID = "ganzkoerper-einsteiger-3";

type Named = Readonly<{ exercise_id: string; exercise_display_name: string }>;

async function seedNames(): Promise<void> {
  await env.DB.batch([
    env.DB.prepare("UPDATE exercises SET name_de = ?2 WHERE id = ?1").bind(
      GLOBAL_EXERCISE_ID,
      NAMES.de,
    ),
    env.DB.prepare(
      "INSERT INTO exercise_translations (exercise_id, locale, name) VALUES (?1, 'es', ?2)" +
        " ON CONFLICT (exercise_id, locale) DO UPDATE SET name = excluded.name",
    ).bind(GLOBAL_EXERCISE_ID, NAMES.es),
  ]);
}

async function readAs<T extends z.ZodType>(
  schema: T,
  token: string,
  path: string,
  language: string,
): Promise<z.infer<T>> {
  const headers = new Headers({ Authorization: "Bearer " + token, "Accept-Language": language });
  const response = await appFetch(path, { headers });

  expect(response.status).toBe(200);
  expect(response.headers.get("Vary")).toContain("Accept-Language");

  return schema.parse(await response.json());
}

/** "exercise_id: exercise_display_name" of each read's first entry, so a wrong row shows too. */
function labels(entries: readonly (Named | undefined)[]): string[] {
  const out: string[] = [];

  for (const entry of entries)
    out.push(entry === undefined ? "-" : entry.exercise_id + ": " + entry.exercise_display_name);

  return out;
}

function expected(): string[] {
  const out: string[] = [];

  for (const name of EXPECTED) out.push(GLOBAL_EXERCISE_ID + ": " + name);

  return out;
}

async function sessionEntries(token: string, path: string): Promise<(Named | undefined)[]> {
  const reads = await Promise.all(
    LANGUAGES.map((language) => readAs(StrengthSchema, token, path, language)),
  );

  const entries: (Named | undefined)[] = [];

  for (const read of reads) entries.push(read.exercises[0]);

  return entries;
}

describe("exercise_display_name on session entries", () => {
  it("follows Accept-Language and keeps exercise_name and exercise_name_de", async () => {
    const token = await userToken("entry-display-session");

    await seedNames();

    const session = await createStrength(token, "2026-11-02");
    const entries = await sessionEntries(token, "/api/sessions/" + session.id);

    expect(labels(entries)).toEqual(expected());
    expect(entries[2]).toMatchObject({ exercise_name: NAMES.en, exercise_name_de: NAMES.de });
  });
});

describe("exercise_display_name on plans and programs", () => {
  it("names a plan entry in the request's language", async () => {
    const token = await userToken("entry-display-plan");

    await seedNames();

    const plan = await createPlan(token, "2026-11-03");

    const reads = await Promise.all(
      LANGUAGES.map((language) => readAs(PlanSchema, token, "/api/plans/" + plan.id, language)),
    );

    const entries: (Named | undefined)[] = [];

    for (const read of reads) entries.push(read.exercises[0]);

    expect(labels(entries)).toEqual(expected());
  });

  it("names a program's exercises in the request's language", async () => {
    const token = await userToken("entry-display-program");

    await seedNames();

    const path = "/api/programs/" + PROGRAM_ID;

    const reads = await Promise.all(
      LANGUAGES.map((language) => readAs(ProgramSchema, token, path, language)),
    );

    const entries: (Named | undefined)[] = [];

    for (const read of reads) entries.push(read.workouts[0]?.exercises[0]);

    expect(labels(entries)).toEqual(expected());
  });
});
