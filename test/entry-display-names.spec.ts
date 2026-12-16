import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import { appFetch } from "./auth-flow";
import { createPlan, PlanSchema } from "./plan-flow";
import { ProgramSchema, RunSchema } from "./program-flow";
import { startRun } from "./program-run-flow";
import { sharedPair } from "./share-flow";
import { createTemplate, TemplateSchema } from "./template-flow";
import {
  createStrength,
  ExerciseSchema,
  GLOBAL_EXERCISE_ID,
  StrengthSchema,
  userToken,
} from "./training-flow";

const NAMES = {
  en: "Barbell Squat",
  de: "Kniebeuge mit Langhantel",
  es: "Sentadilla con barra",
  pt: "Agachamento com barra",
  uk: "присідання зі штангою",
  ar: "القرفصاء بالبار",
} as const;

const LANGUAGES = ["en-US,en", "de-DE,de", "es-MX,es", "pt-BR,pt", "uk-UA,uk", "fr"] as const;

const EXPECTED = [NAMES.en, NAMES.de, NAMES.es, NAMES.pt, NAMES.uk, NAMES.en];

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

const CurrentRunSchema = z.object({ run: RunSchema.nullable() });

const ProgressionSchema = z.object({
  exercises: z.array(z.object({ exercise_id: z.string(), exercise_display_name: z.string() })),
});

const HistorySchema = z.object({ exercise: ExerciseSchema });

const LOCALE_EDGES = ["export-page.ts", "training-support.ts"];

function routeMatches(pattern: Readonly<RegExp>): string[] {
  const hits: string[] = [];

  for (const { file, source } of env.TEST_ROUTE_SOURCES) if (pattern.test(source)) hits.push(file);

  return hits.toSorted();
}

function readAll<T extends z.ZodType>(
  schema: T,
  auth: string,
  path: string,
): Promise<z.infer<T>[]> {
  return Promise.all(LANGUAGES.map((language) => readAs(schema, auth, path, language)));
}

function squatEntry(entries: readonly Named[] | undefined): Named | undefined {
  if (entries === undefined) return undefined;

  for (const entry of entries) if (entry.exercise_id === GLOBAL_EXERCISE_ID) return entry;

  return undefined;
}

describe("single owner of request locale in routes", () => {
  it("calls requestLocale only where requireUser does not run", () => {
    expect(
      routeMatches(/\brequestLocale\s*\(/u),
      "Routes behind requireUser read c.get('locale'). requestLocale() belongs in requireUser and on the export page, which has no bearer middleware.",
    ).toEqual(LOCALE_EDGES);

    expect(
      routeMatches(/header\(\s*["']Vary["']\s*,\s*["']Accept-Language["']\s*\)/u),
      "requireUser already sets Vary: Accept-Language. Set it only there and on the export page.",
    ).toEqual(LOCALE_EDGES);
  });
});

describe("exercise_display_name on templates and program runs", () => {
  it("names entries on templates and current program runs", async () => {
    await seedNames();

    const token = await userToken("entry-display-plans-runs");
    const template = await createTemplate(token, { title: "Beine" });

    await startRun(token, {});

    const templateEntries: (Named | undefined)[] = [];
    const runEntries: (Named | undefined)[] = [];

    for (const read of await readAll(TemplateSchema, token, "/api/templates/" + template.id))
      templateEntries.push(read.exercises[0]);

    for (const read of await readAll(CurrentRunSchema, token, "/api/program-runs/current"))
      runEntries.push(squatEntry(read.run?.exercises));

    expect(labels(templateEntries)).toEqual(expected());
    expect(labels(runEntries)).toEqual(expected());
  });
});

describe("exercise_display_name on progression, history, and shares", () => {
  it("names entries on progression, history, and shared sessions", async () => {
    await seedNames();

    const pair = await sharedPair("entry-display-more", ["training"]);
    const token = pair.owner.token;
    const session = await createStrength(token, new Date().toISOString().slice(0, 10));
    const progressEntries: (Named | undefined)[] = [];
    const historyEntries: Named[] = [];

    for (const read of await readAll(ProgressionSchema, token, "/api/stats/progression?weeks=4"))
      progressEntries.push(squatEntry(read.exercises));

    const historyPath = "/api/exercises/" + GLOBAL_EXERCISE_ID + "/history";

    for (const read of await readAll(HistorySchema, token, historyPath))
      historyEntries.push({
        exercise_id: read.exercise.id,
        exercise_display_name: read.exercise.display_name,
      });

    const sharedPath = "/api/users/" + pair.owner.userId + "/sessions/" + session.id;

    expect(labels(progressEntries)).toEqual(expected());
    expect(labels(historyEntries)).toEqual(expected());
    expect(labels(await sessionEntries(pair.viewer.token, sharedPath))).toEqual(expected());
  });
});

const ExportSessionsSchema = z.object({
  sessions: z.array(
    z.object({
      exercises: z.array(z.object({ exercise_id: z.string(), exercise_display_name: z.string() })),
    }),
  ),
});

describe("exercise_display_name on the account export", () => {
  it("uses the request language", async () => {
    await seedNames();

    const token = await userToken("entry-display-export");
    await createStrength(token, new Date().toISOString().slice(0, 10));

    const document = await readAs(ExportSessionsSchema, token, "/api/export", "es");
    const exercise = document.sessions[0]?.exercises[0];

    expect(exercise?.exercise_id).toBe(GLOBAL_EXERCISE_ID);
    expect(exercise?.exercise_display_name).toBe(NAMES.es);
  });
});
