import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import { acceptedLocale, requestLocale } from "../src/domain/locale";
import { appFetch } from "./auth-flow";
import { createOwn, exportedOwn } from "./own-exercise-flow";
import { ExerciseSchema, send, userToken } from "./training-flow";

const ListSchema = z.object({ exercises: z.array(ExerciseSchema) });

const SQUAT = "barbell-squat";

const OWN = { kind: "strength", muscles: [{ muscle: "chest", role: "primary" }] };

/** German and two English steps, as the catalog migrations seed them. */
async function seedSquat(): Promise<void> {
  await env.DB.prepare(
    "UPDATE exercises SET name_de = 'Kniebeuge mit Langhantel'," +
      ' instructions = \'["Stand under the bar.","Squat down."]\',' +
      ' instructions_de = \'["Stell dich unter die Stange.","Geh in die Hocke."]\' WHERE id = ?1',
  )
    .bind(SQUAT)
    .run();
}

async function translateSquat(instructions: readonly string[]): Promise<void> {
  await env.DB.prepare(
    "INSERT INTO exercise_translations (exercise_id, locale, name, instructions)" +
      " VALUES (?1, 'es', 'Sentadilla con barra', ?2)" +
      " ON CONFLICT (exercise_id, locale) DO UPDATE SET instructions = excluded.instructions",
  )
    .bind(SQUAT, JSON.stringify(instructions))
    .run();
}

async function fetchAs(token: string, path: string, language = ""): Promise<Response> {
  const headers = new Headers({ Authorization: "Bearer " + token });

  if (language !== "") headers.set("Accept-Language", language);

  const response = await appFetch(path, { headers });

  expect(response.status).toBe(200);

  return response;
}

async function exerciseAs(token: string, path: string, language = "") {
  return ExerciseSchema.parse(await (await fetchAs(token, path, language)).json());
}

function insertTranslation(locale: string, instructions: string): Promise<D1Result> {
  return env.DB.prepare(
    "INSERT INTO exercise_translations (exercise_id, locale, name, instructions)" +
      " VALUES (?1, ?2, 'x', ?3)",
  )
    .bind(SQUAT, locale, instructions)
    .run();
}

describe("request locale", () => {
  it("reads the best supported language of Accept-Language", () => {
    expect(acceptedLocale("es-MX,es;q=0.9,en;q=0.8")).toBe("es");
    expect(acceptedLocale("fr-FR, de;q=0.5, en;q=0.7")).toBe("en");
    expect(acceptedLocale("fr, it")).toBeUndefined();
    expect(acceptedLocale("es;q=0, de")).toBe("de");
    expect(acceptedLocale("")).toBeUndefined();
  });

  it("accepts Portuguese, which falls back to the English catalog names", () => {
    expect(acceptedLocale("pt-BR,pt;q=0.9,en;q=0.8")).toBe("pt");
    expect(acceptedLocale("pt-PT")).toBe("pt");
  });

  it("accepts Ukrainian, which falls back to the English catalog names", () => {
    expect(acceptedLocale("uk-UA,uk;q=0.9,en;q=0.8")).toBe("uk");
    expect(acceptedLocale("uk")).toBe("uk");
  });

  it("accepts Arabic, which falls back to the English catalog names", () => {
    expect(acceptedLocale("ar-SA,ar;q=0.9,en;q=0.8")).toBe("ar");
    expect(acceptedLocale("ar-EG")).toBe("ar");
    expect(acceptedLocale("ar")).toBe("ar");
  });

  it("lets ?locale= win and falls back to English", () => {
    expect(requestLocale("de", "es")).toBe("de");
    expect(requestLocale("xx", "es-ES")).toBe("es");
    expect(requestLocale("pt", "en")).toBe("pt");
    expect(requestLocale("uk", "en")).toBe("uk");
    expect(requestLocale("ar", "en")).toBe("ar");
    expect(requestLocale("", "")).toBe("en");
  });
});

describe("catalog display_name", () => {
  it("follows Accept-Language and keeps the old fields", async () => {
    const token = await userToken("display-locale");

    await seedSquat();
    await translateSquat(["Ponte bajo la barra.", "Baja en sentadilla."]);

    expect(await exerciseAs(token, "/api/exercises/" + SQUAT, "es-MX,es;q=0.9")).toMatchObject({
      name: "Barbell Squat",
      name_de: "Kniebeuge mit Langhantel",
      display_name: "Sentadilla con barra",
      display_instructions: ["Ponte bajo la barra.", "Baja en sentadilla."],
    });
  });

  it("lets ?locale= win and lists English by default", async () => {
    const token = await userToken("display-query");

    await seedSquat();

    const german = await exerciseAs(token, "/api/exercises/" + SQUAT + "?locale=de", "es");

    expect(german.display_name).toBe("Kniebeuge mit Langhantel");
    expect(german.display_instructions).toEqual([
      "Stell dich unter die Stange.",
      "Geh in die Hocke.",
    ]);

    const response = await fetchAs(token, "/api/exercises", "en-US");
    const { exercises } = ListSchema.parse(await response.json());
    const names = new Map<string, string>();

    for (const exercise of exercises) names.set(exercise.id, exercise.display_name);

    expect(names.get(SQUAT)).toBe("Barbell Squat");
    expect(response.headers.get("Vary")).toContain("Accept-Language");
  });

  it("falls back to the English steps when only the name is translated", async () => {
    const token = await userToken("display-name-only");

    await seedSquat();
    await translateSquat([]);

    const exercise = await exerciseAs(token, "/api/exercises/" + SQUAT + "?locale=es");

    expect(exercise.display_name).toBe("Sentadilla con barra");
    expect(exercise.display_instructions).toEqual(["Stand under the bar.", "Squat down."]);
  });
});

describe("catalog display_name in Portuguese", () => {
  it("answers with the English name and steps until the catalog has pt rows", async () => {
    const token = await userToken("display-pt");

    await seedSquat();

    const header = await exerciseAs(token, "/api/exercises/" + SQUAT, "pt-BR,pt;q=0.9");
    const query = await exerciseAs(token, "/api/exercises/" + SQUAT + "?locale=pt");

    for (const exercise of [header, query]) {
      expect(exercise.display_name).toBe("Barbell Squat");
      expect(exercise.display_instructions).toEqual(["Stand under the bar.", "Squat down."]);
    }
  });
});

describe("catalog display_name in Ukrainian", () => {
  it("answers with the English name and steps until the catalog has uk rows", async () => {
    const token = await userToken("display-uk");

    await seedSquat();

    const header = await exerciseAs(token, "/api/exercises/" + SQUAT, "uk-UA,uk;q=0.9");
    const query = await exerciseAs(token, "/api/exercises/" + SQUAT + "?locale=uk");

    for (const exercise of [header, query]) {
      expect(exercise.display_name).toBe("Barbell Squat");
      expect(exercise.display_instructions).toEqual(["Stand under the bar.", "Squat down."]);
    }
  });
});

describe("own exercises and the table", () => {
  it("shows an own exercise under its own name in every language", async () => {
    const token = await userToken("display-own");
    const own = await createOwn(token, { ...OWN, name: "Brustpresse Studio" });

    expect(own.display_name).toBe("Brustpresse Studio");
    expect((await exerciseAs(token, "/api/exercises/" + own.id + "?locale=es")).display_name).toBe(
      "Brustpresse Studio",
    );
    expect((await exportedOwn(token, own.id))?.display_name).toBe("Brustpresse Studio");
  });

  it("drops the translations of a deleted own exercise", async () => {
    const token = await userToken("display-delete");
    const own = await createOwn(token, { ...OWN, name: "Eigenes Rudern" });

    await env.DB.prepare(
      "INSERT INTO exercise_translations (exercise_id, locale, name) VALUES (?1, 'es', 'Remo')",
    )
      .bind(own.id)
      .run();

    expect((await send(token, "DELETE", "/api/exercises/" + own.id)).status).toBe(200);

    const left = await env.DB.prepare(
      "SELECT count(*) AS n FROM exercise_translations WHERE exercise_id = ?1",
    )
      .bind(own.id)
      .first("n");

    expect(left).toBe(0);
  });

  it("refuses a locale or steps the table does not allow", async () => {
    await seedSquat();

    await expect(insertTranslation("fr", "[]")).rejects.toThrow("CHECK constraint failed");
    await expect(insertTranslation("es", '{"a":1}')).rejects.toThrow("CHECK constraint failed");
  });
});
