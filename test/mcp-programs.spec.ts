import { describe, expect, it } from "vitest";
import { z } from "zod";

import { structured, toolErrorCode } from "./mcp-flow";
import { customProgramBody, ProgramListSchema, ProgramSchema, RunSchema } from "./program-flow";
import { userToken } from "./training-flow";

const ProgressSchema = z.strictObject({ run: RunSchema.nullable() });

const START = JSON.stringify({ program_id: "ganzkoerper-einsteiger-3" });

describe("mcp program tools", () => {
  it("lists the built-in programs", async () => {
    const token = await userToken("mcp-pg-list");
    const { programs } = ProgramListSchema.parse(await structured(token, "list_programs", "{}"));

    expect(programs[0]).toMatchObject({ id: "ganzkoerper-einsteiger-3", builtin: true });
  });

  it("creates a program like POST /api/programs", async () => {
    const token = await userToken("mcp-pg-create");

    const program = ProgramSchema.parse(
      await structured(token, "create_program", customProgramBody()),
    );

    expect(program).toMatchObject({ builtin: false, title: "Mein Plan" });
  });

  it("starts a program, reads progress, and refuses a second start without replace", async () => {
    const token = await userToken("mcp-pg-start");

    expect(
      ProgressSchema.parse(await structured(token, "get_program_progress", "{}")).run,
    ).toBeNull();

    const run = RunSchema.parse(await structured(token, "start_program", START));
    const progress = ProgressSchema.parse(await structured(token, "get_program_progress", "{}"));

    expect(progress.run).toMatchObject({ id: run.id, sessions_total: 24, next: { number: 1 } });
    expect(await toolErrorCode(token, "start_program", START)).toBe("conflict");
    expect(await toolErrorCode(token, "get_program_progress", '{"run_id":"nope"}')).toBe(
      "not_found",
    );
  });
});
