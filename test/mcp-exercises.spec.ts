import { describe, expect, it } from "vitest";
import { z } from "zod";

import { callTool, structured, toolErrorCode } from "./mcp-flow";
import { createOwn, patchOwn } from "./own-exercise-flow";
import { ExerciseSchema, userToken } from "./training-flow";

const SearchSchema = z.object({
  exercises: z.array(z.object({ id: z.string(), custom: z.boolean() })),
});

const CURL = JSON.stringify({
  name: "Kabelcurl Studio",
  kind: "strength",
  muscles: [{ muscle: "biceps", role: "primary" }],
  equipment: "cable",
});

describe("mcp create_exercise", () => {
  it("creates an own exercise like POST /api/exercises", async () => {
    const token = await userToken("mcp-ex-create");
    const exercise = ExerciseSchema.parse(await structured(token, "create_exercise", CURL));

    expect(exercise).toMatchObject({ muscle_group: "arms", equipment: "cable" });
    expect(exercise.user_id).not.toBeNull();
  });

  it("refuses a catalog name, free-text groups and bike", async () => {
    const token = await userToken("mcp-ex-refuse");
    const leg = JSON.stringify({ name: "Beinpresse", kind: "strength", muscle_group: "legs" });
    const free = JSON.stringify({ name: "Fliegende", kind: "strength", muscle_group: "Brust" });
    const bike = JSON.stringify({ name: "Rad", kind: "bike" });

    expect(await toolErrorCode(token, "create_exercise", leg)).toBe("conflict");
    expect((await callTool(token, "create_exercise", free)).isError).toBe(true);
    expect((await callTool(token, "create_exercise", bike)).isError).toBe(true);
  });
});

describe("mcp search_exercises with own exercises", () => {
  it("lists own exercises first and leaves archived ones out", async () => {
    const token = await userToken("mcp-ex-search");

    const own = await createOwn(token, {
      name: "Zug Studio",
      kind: "strength",
      muscle_group: "back",
    });

    const gone = await createOwn(token, {
      name: "Zug Alt",
      kind: "strength",
      muscle_group: "back",
    });

    await patchOwn(token, gone.id, { archived: true });

    const { exercises } = SearchSchema.parse(
      await structured(token, "search_exercises", '{"query":"zug","limit":100}'),
    );

    expect(exercises[0]).toEqual({ id: own.id, custom: true });
    expect(exercises.map((exercise) => exercise.id)).not.toContain(gone.id);
  });

  it("does not show another user's exercise", async () => {
    const own = await createOwn(await userToken("mcp-ex-a"), {
      name: "Geheimpresse",
      kind: "strength",
      muscle_group: "chest",
    });

    const other = await userToken("mcp-ex-b");
    const found = await structured(other, "search_exercises", '{"query":"geheimpresse"}');

    expect(JSON.stringify(found)).not.toContain(own.id);
  });
});
