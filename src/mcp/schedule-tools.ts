import { z } from "zod";
import { days, edit } from "../services/ai-schema";
import { saveEdit, saveSchedule } from "../services/ai-schedule";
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
      "Replace the title, date and all exercises of your planned standalone workout, one workout only. Use updated_at from list_plans with detail as revision. Include all exercises to keep. Not for program or routine generated workouts.",
    annotations: { ...WRITE, destructiveHint: true },
    input: edit.extend({ revision: z.string().min(1) }),
    run: async (input) =>
      (await saveEdit(ctx, { kind: "edit", id: input.id, day: input.day }, input.revision))
        ? toolResult("Updated.", { id: input.id })
        : toolError("validation", "Invalid or changed workout."),
  });
};

export const planningTools = [...planTools, scheduleTools];
