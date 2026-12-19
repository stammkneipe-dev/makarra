import { z } from "zod";
import { listPrograms } from "../db/programs";
import { currentRun, findRun } from "../db/program-runs";
import { listReadyWorkouts } from "../db/ready-workouts";
import { berlinToday } from "../domain/dates";
import { programCreateSchema, programRunCreateSchema } from "../program-schemas";
import { startProgramRun } from "../services/program-runs";
import { createProgram } from "../services/programs";
import type { Program } from "../program-types";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { plural, READ_ONLY, toolError, toolResult, WRITE } from "./tool-kit";

const WEIGHTS =
  "Weights are kg; a dumbbell weight is per dumbbell, and dumbbell exercises in Makarra's " +
  "programs go up 2 kg.";

/** The fields a program summary reads; the full Program fits. */
type ProgramSummaryInput = {
  readonly id: string;
  readonly builtin: boolean;
  readonly display_title: string;
  readonly experience: Program["experience"];
  readonly equipment: Program["equipment"];
  readonly sessions_per_week: number;
  readonly weeks: number;
  readonly deload_week: number | null;
  readonly categories: readonly Program["categories"][number][];
  readonly requires: readonly Program["requires"][number][];
  readonly workouts: readonly unknown[];
};

type ProgramSummary = {
  id: string;
  builtin: boolean;
  title: string;
  experience: Program["experience"];
  equipment: Program["equipment"];
  sessions_per_week: number;
  weeks: number;
  deload_week?: number;
  categories: readonly Program["categories"][number][];
  requires: readonly Program["requires"][number][];
  workout_count: number;
};

/** The program row without its workouts: enough to pick one and start it. */
function programSummary(program: ProgramSummaryInput): ProgramSummary {
  const out: ProgramSummary = {
    id: program.id,
    builtin: program.builtin,
    title: program.display_title,
    experience: program.experience,
    equipment: program.equipment,
    sessions_per_week: program.sessions_per_week,
    weeks: program.weeks,
    categories: program.categories,
    requires: program.requires,
    workout_count: program.workouts.length,
  };

  if (program.deload_week !== null) out.deload_week = program.deload_week;

  return out;
}

function readTools(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "list_programs",
    title: "List training programs",
    description:
      "Multi-week programs as summaries: built-in first (builtin: true), then the user's own. " +
      "requires lists equipment beyond bodyweight; equipment home means bodyweight only. " +
      "detail: true adds workouts, exercises, targets, and progression rules. " +
      WEIGHTS,
    annotations: READ_ONLY,
    input: z.strictObject({
      detail: z.boolean().default(false).describe("Include workouts and exercises"),
    }),
    run: async (input) => {
      const programs = await listPrograms(context.db, context.userId, context.locale);

      return toolResult(plural(programs.length, "program", "programs") + ".", {
        programs: input.detail
          ? programs
          : programs.map((program: ProgramSummaryInput) => programSummary(program)),
      });
    },
  });

  registry.add({
    name: "get_program_progress",
    title: "Get program progress",
    description:
      "The running program (or run_id): sessions done of total, next workout and plan, target " +
      "weights, and once completed a summary with gains. run is null without a program.",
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

function readyWorkoutTools(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "list_ready_workouts",
    title: "List ready workouts",
    description:
      "Makarra's built-in single workouts (mostly 10-15 min at home) with categories, requires " +
      "(equipment beyond bodyweight) and estimated_minutes. Plan one with create_plan.",
    annotations: READ_ONLY,
    input: z.strictObject({}),
    run: async () => {
      const workouts = await listReadyWorkouts(context.db, context.locale);

      return toolResult(plural(workouts.length, "ready workout", "ready workouts") + ".", {
        ready_workouts: workouts,
      });
    },
  });
}

function writeTools(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "start_program",
    title: "Start a training program",
    description:
      "Starts a program (program_id) or repeats an own run (repeat_of). weekdays plans the next " +
      "7 days at once; without them the app plans each session on the day. Only one program " +
      "runs: replace: true ends the running one, otherwise it is a conflict. " +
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
      "Creates an own program: workouts of exercises (sets, reps, rest, main, progression, " +
      "optional warmup_sets) or template_id. Without a rule, strength gets linear +5 kg for legs " +
      "and +2.5 kg otherwise; cardio gets none. " +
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

export const programTools: readonly ToolRegistration[] = [readTools, readyWorkoutTools, writeTools];
