import { z } from "zod";
import { listPrograms } from "../db/programs";
import { currentRun, findRun } from "../db/program-runs";
import { berlinToday } from "../domain/dates";
import { programCreateSchema, programRunCreateSchema } from "../program-schemas";
import { startProgramRun } from "../services/program-runs";
import { createProgram } from "../services/programs";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { plural, READ_ONLY, toolError, toolResult, WRITE } from "./tool-kit";

const WEIGHTS =
  "Weights are kg; a dumbbell weight is per dumbbell, and dumbbell exercises in Makarra's " +
  "programs go up 2 kg.";

function readTools(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "list_programs",
    title: "List training programs",
    description:
      "Multi-week programs: Makarra's built-in ones first (builtin: true), then the user's own. " +
      "Each has workouts that alternate (session n is workout (n - 1) mod workouts), targets, and a " +
      "progression rule per exercise (none, linear, or double). " +
      WEIGHTS,
    annotations: READ_ONLY,
    input: z.strictObject({}),
    run: async () => {
      const programs = await listPrograms(context.db, context.userId, context.locale);

      return toolResult(plural(programs.length, "program", "programs") + ".", { programs });
    },
  });

  registry.add({
    name: "get_program_progress",
    title: "Get program progress",
    description:
      "The running program (or the named run): sessions done of total, the next workout and its " +
      "plan, current target weights per exercise, and once completed a summary with gains. " +
      "run is null without a program.",
    annotations: READ_ONLY,
    input: z.strictObject({ run_id: z.string().min(1).max(80).optional() }),
    run: async (input) => {
      const today = berlinToday(context.clock());

      const run =
        input.run_id === undefined
          ? await currentRun(context.db, context.userId, today, context.locale)
          : await findRun(context.db, input.run_id, context.userId, today, context.locale);

      if (input.run_id !== undefined && run === undefined)
        return toolError("not_found", "No such run.");

      return toolResult(run === undefined ? "No program running." : run.title + ".", {
        run: run ?? null,
      });
    },
  });
}

function writeTools(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "start_program",
    title: "Start a training program",
    description:
      "Starts a program (program_id) or repeats an own run (repeat_of, its end weights become start " +
      "weights). weekdays (ISO, 1 is Monday) plan the next 7 days at once and daily after; without " +
      "them the app plans each session on the day. A plan of the run marked done counts as the next " +
      "session. Only one program runs at a time: replace: true ends the running one, otherwise it " +
      "is a conflict. " +
      WEIGHTS,
    annotations: WRITE,
    input: programRunCreateSchema,
    run: async (input) => {
      const started = await startProgramRun(
        context.db,
        input,
        context.userId,
        context.clock,
        context.locale,
      );

      if (!started.ok) return toolError(started.body.error.code, started.body.error.message);

      return toolResult("Program started.", { ...started.run });
    },
  });

  registry.add({
    name: "create_program",
    title: "Create a training program",
    description:
      "Creates an own program. Each workout is a list of exercises (sets, reps, rest, main, " +
      "progression, optional warmup_sets) or a template_id to copy with its warm-ups. Without a " +
      "rule, strength gets linear +5 kg for legs and +2.5 kg otherwise; cardio gets none. Only " +
      "work sets count for progression; warm-ups are copied into plans as they are. " +
      WEIGHTS,
    annotations: WRITE,
    input: programCreateSchema,
    run: async (input) => {
      const created = await createProgram(context.db, input, context.userId, context.locale);

      if (!created.ok) return toolError(created.body.error.code, created.body.error.message);

      const summary = created.replay ? "Program already exists." : "Program created.";

      return toolResult(summary, { ...created.program });
    },
  });
}

export const programTools: readonly ToolRegistration[] = [readTools, writeTools];
