import { z } from "zod";
import { ownerInput, athletesTool, athletePlan } from "./athletes";
import { deletePlan, findPlan, findPlanByRequest, insertPlan, listPlans } from "../db/plans";
import { findTemplate } from "../db/templates";
import { planCreateSchema, planExerciseCreateSchema, planListQuerySchema } from "../plan-schemas";
import { afterProgramPlan } from "../services/program-runs";
import { preparePlan } from "../services/plans";
import { dateSchema, zodIssues } from "../schemas";
import type { Routine } from "../domain/routines";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import {
  DESTRUCTIVE,
  issueText,
  plural,
  READ_ONLY,
  toolError,
  toolResult,
  WRITE,
} from "./tool-kit";

const createInput = z.strictObject({
  owner: ownerInput,
  planned_on: dateSchema.describe("Training day, YYYY-MM-DD (Europe/Berlin)"),
  template_id: z.string().min(1).max(80).optional().describe("Copy exercises and sets from it"),
  exercises: z
    .array(planExerciseCreateSchema)
    .min(1)
    .max(30)
    .readonly()
    .optional()
    .describe(
      "Instead of template_id. Strength sets: reps, optional weight_kg (kg). Time exercises " +
        "(measure time, e.g. plank): duration_s (target seconds), optional weight_kg. Cardio sets: " +
        "duration_s (seconds), optional distance_m, level. rest_seconds defaults to 120. " +
        "warmup_sets: lighter strength sets before the work sets, same shape, rest_seconds " +
        "defaults to 60, never counted in stats; not allowed on cardio. superset: the same number " +
        "(1-15) on 2 to 4 adjacent strength exercises; the user alternates their sets and rests " +
        "after each round, with the rest_seconds of the set that closes the round.",
    ),
  title: z.string().optional().describe("Defaults to the template title"),
  notes: z.string().nullable().optional(),
  client_request_id: z.string().optional().describe("Repeat it to make a retry safe"),
});

type CreateInput = z.infer<typeof createInput>;

type PlanBody =
  | { readonly ok: true; readonly body: z.infer<typeof planCreateSchema> }
  | { readonly ok: false; readonly error: string };

type PlanExerciseBody = z.input<typeof planExerciseCreateSchema>;

type PlanSetBody = PlanExerciseBody["sets"][number];

/**
 * A strength set carries no interval fields; set-kind refuses them on strength exercises. A time
 * set carries its hold only, set-kind refuses distance and level there.
 */
function planSetBody(set: Readonly<Routine["exercises"][number]["sets"][number]>): PlanSetBody {
  const target = { reps: set.reps, weight_kg: set.weight_kg, rest_seconds: set.rest_seconds };

  if (set.duration_s === null) return target;

  if (set.distance_m === null && set.level === null)
    return { ...target, duration_s: set.duration_s };

  return { ...target, duration_s: set.duration_s, distance_m: set.distance_m, level: set.level };
}

/** The template's exercises as plan create exercises: same order, warm-ups, sets, and target weights. */
function templateExercises(template: Readonly<Routine>): PlanExerciseBody[] {
  return template.exercises.map((exercise) => ({
    exercise_id: exercise.exercise_id,
    notes: exercise.notes,
    superset: exercise.superset,
    warmup_sets: exercise.warmup_sets.map(planSetBody),
    sets: exercise.sets.map(planSetBody),
  }));
}

/** Builds the REST create body, so the plan passes exactly the checks POST /api/plans runs. */
async function planBody(context: ToolContext, input: Readonly<CreateInput>): Promise<PlanBody> {
  if ((input.template_id === undefined) === (input.exercises === undefined))
    return { ok: false, error: "Give either template_id or exercises." };

  const template =
    input.template_id === undefined
      ? undefined
      : await findTemplate(context.db, input.template_id, context.userId, context.locale);

  if (input.template_id !== undefined && template === undefined)
    return { ok: false, error: "No such template." };

  const parsed = planCreateSchema.safeParse({
    planned_on: input.planned_on,
    title: input.title ?? template?.title,
    notes: input.notes,
    client_request_id: input.client_request_id,
    exercises: template === undefined ? input.exercises : templateExercises(template),
  });

  if (!parsed.success) return { ok: false, error: issueText(zodIssues(parsed.error.issues)) };

  return { ok: true, body: parsed.data };
}

function listPlansTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "list_plans",
    title: "List training plans",
    description:
      "Planned workouts, oldest planned_on first. Filter with from and to, inclusive dates " +
      "YYYY-MM-DD (Europe/Berlin). Each plan's status is planned, done, or skipped.",
    annotations: READ_ONLY,
    input: planListQuerySchema.extend({ owner: ownerInput }),
    run: async (input) => {
      if (input.owner !== undefined && input.owner !== context.userId)
        return athletePlan(context, input.owner, { kind: "list", query: input });

      const plans = await listPlans(
        context.db,
        context.userId,
        input.from ?? null,
        input.to ?? null,
        context.locale,
      );

      return toolResult(plural(plans.length, "plan", "plans") + ".", { plans });
    },
  });
}

function createPlanTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "create_plan",
    title: "Create a training plan",
    description:
      "Plans a workout for a day. Give exactly one of template_id (warm-ups and supersets kept) " +
      "or exercises. title is required when there is no template. The app shows it on that day. " +
      "Use search_exercises for exercise ids.",
    annotations: WRITE,
    input: createInput,
    run: async (input) => {
      const built = await planBody(context, input);

      if (!built.ok) return toolError("validation", built.error);

      if (input.owner !== undefined && input.owner !== context.userId)
        return athletePlan(context, input.owner, { kind: "create", body: built.body });

      const requestId = built.body.client_request_id;

      const replay =
        requestId === undefined
          ? undefined
          : await findPlanByRequest(context.db, requestId, context.userId, context.locale);

      if (replay !== undefined) return toolResult("Plan already exists.", { ...replay });

      const prepared = await preparePlan(context.db, built.body, context.userId);

      if (!prepared.ok) return toolError(prepared.body.error.code, prepared.body.error.message);

      await insertPlan(context.db, prepared.plan);

      const plan = await findPlan(context.db, prepared.plan.id, context.userId, context.locale);

      return toolResult("Planned " + prepared.plan.title + " on " + prepared.plan.plannedOn + ".", {
        ...plan,
      });
    },
  });
}

function deletePlanTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "delete_plan",
    title: "Delete a training plan",
    description:
      "Deletes one of the user's plans by id, in any status. Logged sessions stay. A program " +
      "plan deleted here is not counted as done; that run's open plans are replanned. A deleted " +
      "routine plan does not come back. For an athlete, only your own plans still marked planned can be deleted.",
    annotations: DESTRUCTIVE,
    input: z.strictObject({ id: z.string().min(1).max(80), owner: ownerInput }),
    run: async (input) => {
      if (input.owner !== undefined && input.owner !== context.userId)
        return athletePlan(context, input.owner, { kind: "delete", id: input.id });
      const plan = await findPlan(context.db, input.id, context.userId, context.locale);

      if (plan === undefined) return toolError("not_found", "No such plan.");

      await deletePlan(context.db, input.id, context.userId);

      const deleted = { status: "deleted", sessionId: null } as const;

      await afterProgramPlan(
        context.db,
        plan,
        deleted,
        context.userId,
        context.clock,
        context.locale,
      );

      return toolResult("Plan deleted.", { deleted: true, id: input.id });
    },
  });
}

export const planTools: readonly ToolRegistration[] = [
  athletesTool,
  listPlansTool,
  createPlanTool,
  deletePlanTool,
];
