import { z } from "zod";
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
