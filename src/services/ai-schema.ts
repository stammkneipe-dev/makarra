import { z } from "zod";
import { isoWeekStart } from "../domain/dates";
import { planExerciseCreateSchema } from "../plan-schemas";
import { weekdaysSchema } from "../template-schemas";

const id = z.string().min(1).max(100);

const exercise = z
  .strictObject({
    id,
    sets: z.int().min(1).max(5),
    reps: z.int().min(1).max(50).optional(),
    seconds: z.int().min(1).max(600).optional(),
    kg: z.number().positive().optional(),
    rest: z.int().min(0).max(300),
  })
  .readonly();

export const day = z
  .strictObject({
    date: z.iso.date(),
    title: z.string().trim().min(1).max(80),
    exercises: z.array(exercise).min(1).max(8).readonly(),
  })
  .readonly();

export const days = z.array(day).min(1).max(7).readonly();
export const edit = z.strictObject({ id, day });
export const start = z.strictObject({ id, weekdays: weekdaysSchema });

/** Plan, program and note changes with their own summaries and checks. */
export const planAction = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("schedule"), days }),
  edit.extend({
    kind: z
      .literal("edit")
      .describe("Replace one saved workout only. Never use it for a series or a program unit."),
  }),
  start.extend({ kind: z.literal("start") }),
  z.strictObject({ kind: z.literal("ready"), id, date: z.iso.date() }),
  z.strictObject({ kind: z.literal("note"), id, text: z.string().trim().min(1).max(400) }),
  z.strictObject({ kind: z.literal("delete"), id }),
  z.strictObject({ kind: z.literal("end") }),
  z.strictObject({
    kind: z
      .literal("days")
      .describe(
        "Change the program's weekdays permanently, for this and all future weeks. For only this week, ask first.",
      ),
    weekdays: weekdaysSchema,
  }),
  z.strictObject({ kind: z.literal("progression"), enabled: z.boolean() }),
  z.strictObject({ kind: z.literal("swap"), id, replacement: id }),
  z.strictObject({
    kind: z.literal("targets"),
    id,
    sets: z.int().min(1).max(10),
    reps: z.int().min(1).max(50),
  }),
]);

export const writeRequest = z.strictObject({ action: planAction });

/** One saved workout by id, for start and cancel. */
export const planIdInput = z.strictObject({ id: z.string().min(1).max(80) });

/** The thing that generates plans: a routine (template with weekdays) or a running program. */
export const seriesSource = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("routine"), template_id: z.string().min(1).max(80) }),
  z.strictObject({ kind: z.literal("program"), program_run_id: z.string().min(1).max(80) }),
]);

export const seriesChange = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("weekdays"), weekdays: weekdaysSchema }),
  z.strictObject({
    kind: z.literal("exercises"),
    plan_id: z.string().min(1).max(80),
    exercises: z.array(planExerciseCreateSchema).min(1).max(30).readonly(),
  }),
]);

/**
 * Monday of the one week to change. Present: only that week's plans change. Absent: the series
 * changes permanently. Never drop or add it silently.
 */
export const weekStart = z.iso
  .date()
  .refine((date) => isoWeekStart(date) === date, "Must be a Monday, YYYY-MM-DD");

export const seriesPreviewInput = z.strictObject({
  source: seriesSource,
  change: seriesChange,
  week_start: weekStart.optional(),
});

export const seriesApplyInput = seriesPreviewInput.extend({
  revision: z.string().min(1).max(200),
});

export type SeriesPreviewAction = Readonly<z.infer<typeof seriesPreviewInput>>;

/** A JSON object from a tool call, already parsed at the MCP boundary. */
export type JsonValue =
  | string
  | number
  | boolean
  | null
  | readonly JsonValue[]
  | { readonly [key: string]: JsonValue };

export type ToolArguments = Readonly<Record<string, JsonValue>>;

/**
 * How far a plan change reaches: one dated workout, only its week, or every future match of the
 * series. A single workout never gets the series scopes.
 */
export type PlanScope = "unit" | "week" | "permanent";

/** Spellings a tool argument may use for the same reach. */
const SYNONYMS = new Map<string, PlanScope>([
  ["once", "unit"],
  ["one", "unit"],
  ["single", "unit"],
  ["unit", "unit"],
  ["this_unit", "unit"],
  ["week", "week"],
  ["weekly", "week"],
  ["this_week", "week"],
  ["always", "permanent"],
  ["future", "permanent"],
  ["permanent", "permanent"],
  ["series", "permanent"],
]);

/** The scope a tool argument names, or undefined for anything else. */
export function parseScope(value: string): PlanScope | undefined {
  return SYNONYMS.get(value.trim().toLowerCase());
}

/** Any other MCP write tool, run on confirm through its own spec with these validated arguments. */
const toolAction = z.strictObject({
  kind: z.literal("tool"),
  name: z.string().min(1).max(80),
  /** The model's argument JSON, validated again through the spec on confirm. */
  input: z.string().min(2).max(20000),
});

export const action = z.discriminatedUnion("kind", [planAction, toolAction]);

export type Action = Readonly<z.infer<typeof action>>;

export const onboarding = z.strictObject({
  frequency: z.int().min(1).max(7),
  equipment: z.string().min(1).max(50),
  target: z.int().min(1).max(14),
});

export type Onboarding = Readonly<z.infer<typeof onboarding>>;

export const stored = z.object({
  action,
  run: id.nullable(),
  summary: z.string(),
  onboarding: onboarding.optional(),
});
