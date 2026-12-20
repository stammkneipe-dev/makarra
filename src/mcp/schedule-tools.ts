import { z } from "zod";
import { berlinToday } from "../domain/dates";
import { days, edit } from "../services/ai-schema";
import { dayExercises, saveSchedule } from "../services/ai-schedule";
import { patchPlan } from "../services/plan-editing";
import { WRITE, toolError, toolResult, type ToolRegistration } from "./tool-kit";
import { planTools } from "./plan-tools";

export const scheduleTools: ToolRegistration = (registry, ctx) => {
  registry.add({
    name: "create_schedule",
    title: "Schedule workouts",
    description:
      "Create up to seven dated workouts atomically, each one workout only: this does not change a routine or program. Use search_exercises ids. Specify reps or seconds, and rest in seconds.",
    annotations: WRITE,
    input: z.strictObject({ days }),
    run: async (input) =>
      (await saveSchedule(ctx, { kind: "schedule", days: input.days }))
        ? toolResult("Scheduled.", { created: input.days.length })
        : toolError("validation", "Check dates, exercise ids and sets."),
  });
  registry.add({
    name: "edit_plan",
    title: "Replace a planned workout",
    description:
      "Replace the title, date and all exercises of one planned workout, standalone or program. Use updated_at from list_plans with detail as revision. Include all exercises to keep. A started unit is refused; cancel it first.",
    annotations: { ...WRITE, destructiveHint: true },
    input: edit.extend({ revision: z.string().min(1) }),
    run: async (input) => {
      const result = await patchPlan(
        ctx.db,
        input.id,
        ctx.userId,
        {
          planned_on: input.day.date,
          title: input.day.title,
          exercises: dayExercises(input.day),
          expected_updated_at: input.revision,
        },
        { now: ctx.clock(), today: berlinToday(ctx.clock()), locale: ctx.locale },
      );

      return result.ok
        ? toolResult("Updated.", { id: input.id })
        : toolError(result.body.error.code, result.body.error.message);
    },
  });
};

export const planningTools = [...planTools, scheduleTools];
