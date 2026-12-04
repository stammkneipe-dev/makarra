import { describe, expect, it } from "vitest";
import { z } from "zod";

import { structured, toolErrorCode } from "./mcp-flow";
import { ExportSchema } from "./read-flow";
import {
  createExercise,
  createStrength,
  failure,
  GLOBAL_EXERCISE_ID,
  send,
  userToken,
} from "./training-flow";

const SettingsSchema = z.strictObject({
  exercise_id: z.string(),
  settings: z.array(z.strictObject({ label: z.string(), value: z.string() })),
  updated_at: z.string().nullable(),
});

type Setting = Readonly<{ label: string; value: string }>;

const PATH = "/api/exercises/" + GLOBAL_EXERCISE_ID + "/settings";

const SEAT: Setting[] = [
  { label: "Sitz", value: "4" },
  { label: "Polster", value: "2" },
];

const VALIDATION = { status: 400, code: "validation" };
const NOT_FOUND = { status: 404, code: "not_found" };

function body(settings: readonly Setting[]): string {
  return JSON.stringify({ settings });
}

async function put(token: string, path: string, settings: readonly Setting[]) {
  const response = await send(token, "PUT", path, body(settings));
  expect(response.status).toBe(200);

  return SettingsSchema.parse(await response.json());
}

async function read(token: string, path: string) {
  const response = await send(token, "GET", path);
  expect(response.status).toBe(200);

  return SettingsSchema.parse(await response.json());
}

function settingsOf(count: number): Setting[] {
  return Array.from({ length: count }, (_, index) => ({ label: "L" + String(index), value: "1" }));
}

describe("exercise settings api", () => {
  it("is empty before anything is stored", async () => {
    const token = await userToken("set-empty");

    expect(await read(token, PATH)).toEqual({
      exercise_id: GLOBAL_EXERCISE_ID,
      settings: [],
      updated_at: null,
    });
  });

  it("stores a catalog exercise's list in order and replaces it as a whole", async () => {
    const token = await userToken("set-replace");

    const saved = await put(token, PATH, SEAT);
    expect(saved.settings).toEqual(SEAT);
    expect(saved.updated_at).not.toBeNull();
    expect((await read(token, PATH)).settings).toEqual(SEAT);

    const grip: Setting[] = [
      { label: "Griff", value: "eng" },
      { label: "Sitz", value: "5" },
    ];

    await put(token, PATH, grip);
    expect((await read(token, PATH)).settings).toEqual(grip);

    expect((await put(token, PATH, [])).updated_at).toBeNull();
    expect((await read(token, PATH)).settings).toEqual([]);
  });

  it("works for an own exercise and trims the text", async () => {
    const token = await userToken("set-own");
    const own = await createExercise(token);
    const path = "/api/exercises/" + own.id + "/settings";

    await put(token, path, [{ label: " Fußplatte ", value: " oben " }]);
    expect((await read(token, path)).settings).toEqual([{ label: "Fußplatte", value: "oben" }]);
    expect((await read(token, PATH)).settings).toEqual([]);
  });
});

describe("exercise settings limits", () => {
  it("takes 5 entries and refuses 6", async () => {
    const token = await userToken("set-max");

    await put(token, PATH, settingsOf(5));
    expect(await failure(token, "PUT", PATH, body(settingsOf(6)))).toEqual(VALIDATION);
    expect((await read(token, PATH)).settings).toHaveLength(5);
  });

  it("refuses long, empty, and repeated labels and a missing list", async () => {
    const token = await userToken("set-invalid");
    const long = "x".repeat(25);

    const refused = await Promise.all(
      [
        [{ label: long, value: "1" }],
        [{ label: "Sitz", value: long }],
        [{ label: " ", value: "1" }],
        [{ label: "Sitz", value: "" }],
        [
          { label: "Sitz", value: "1" },
          { label: "sitz", value: "2" },
        ],
      ].map((settings: readonly Setting[]) => failure(token, "PUT", PATH, body(settings))),
    );

    expect(refused).toEqual(refused.map(() => VALIDATION));

    expect(await failure(token, "PUT", PATH, "{}")).toEqual(VALIDATION);
    expect(await failure(token, "PUT", PATH, "not json")).toEqual(VALIDATION);
    await put(token, PATH, [{ label: "x".repeat(24), value: "y".repeat(24) }]);
  });

  it("answers 404 for an unknown exercise", async () => {
    const token = await userToken("set-unknown");
    const path = "/api/exercises/no-such-exercise/settings";

    expect(await failure(token, "GET", path)).toEqual(NOT_FOUND);
    expect(await failure(token, "PUT", path, body(SEAT))).toEqual(NOT_FOUND);
  });
});

describe("exercise settings isolation", () => {
  it("keeps each user's list apart and hides another user's own exercise", async () => {
    const tokenA = await userToken("set-iso-a");
    const tokenB = await userToken("set-iso-b");
    const own = await createExercise(tokenA);
    const ownPath = "/api/exercises/" + own.id + "/settings";

    await put(tokenA, PATH, SEAT);
    await put(tokenA, ownPath, SEAT);
    expect((await read(tokenB, PATH)).settings).toEqual([]);

    await put(tokenB, PATH, [{ label: "Sitz", value: "7" }]);
    expect((await read(tokenA, PATH)).settings).toEqual(SEAT);

    expect(await failure(tokenB, "GET", ownPath)).toEqual(NOT_FOUND);
    expect(await failure(tokenB, "PUT", ownPath, body(SEAT))).toEqual(NOT_FOUND);
    expect((await read(tokenA, ownPath)).settings).toEqual(SEAT);
  });

  it("drops an own exercise's settings with the exercise", async () => {
    const token = await userToken("set-drop");
    const own = await createExercise(token);
    const path = "/api/exercises/" + own.id + "/settings";

    await put(token, path, SEAT);
    expect((await send(token, "DELETE", "/api/exercises/" + own.id)).status).toBe(200);
    expect(await failure(token, "GET", path)).toEqual(NOT_FOUND);
  });
});

describe("exercise settings in the export and mcp", () => {
  it("exports only the user's non-empty lists", async () => {
    const token = await userToken("set-export");
    const other = await userToken("set-export-b");
    const own = await createExercise(token);

    await put(token, PATH, SEAT);
    await put(token, "/api/exercises/" + own.id + "/settings", []);
    await put(other, PATH, [{ label: "Fremd", value: "9" }]);

    const response = await send(token, "GET", "/api/export");
    const document = ExportSchema.parse(await response.json());

    expect(document.exercise_settings).toEqual([
      expect.objectContaining({ exercise_id: GLOBAL_EXERCISE_ID, settings: SEAT }),
    ]);
  });

  it("reads them with get_exercise_settings and in get_session", async () => {
    const token = await userToken("set-mcp");
    const session = await createStrength(token, "2026-11-20");
    await put(token, PATH, SEAT);

    const args = JSON.stringify({ exercise_id: GLOBAL_EXERCISE_ID });

    expect(SettingsSchema.parse(await structured(token, "get_exercise_settings", args))).toEqual(
      expect.objectContaining({ settings: SEAT }),
    );

    const unknown = JSON.stringify({ exercise_id: "no-such-exercise" });

    expect(await toolErrorCode(token, "get_exercise_settings", unknown)).toBe("not_found");

    const entries = z
      .object({ exercises: z.array(z.object({ settings: z.array(z.unknown()) })) })
      .parse(await structured(token, "get_session", JSON.stringify({ id: session.id })));

    expect(entries.exercises[0]?.settings).toEqual(SEAT);
  });
});
