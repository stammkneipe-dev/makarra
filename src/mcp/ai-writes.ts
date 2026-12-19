import { planningTools } from "./schedule-tools";
import type { ToolContext, ToolRegistry } from "./tool-kit";
import type { Action } from "../services/ai-schema";
import { prepareDay } from "../services/ai-schedule";

type Write = Extract<Action, { kind: "schedule" | "edit" | "delete" }>;

async function command(ctx: ToolContext, action: Write, revision: string | null) {
  if (action.kind === "edit")
    return { name: "edit_plan", input: { id: action.id, day: action.day, revision } };

  if (action.kind === "delete") return { name: "delete_plan", input: { id: action.id } };
  const first = action.days[0];

  if (first && action.days.length === 1) {
    const draft = await prepareDay(ctx, first);

    return draft ? { name: "create_plan", input: draft.body } : null;
  }

  return { name: "create_schedule", input: { days: action.days } };
}

export async function confirmedWrite(
  ctx: ToolContext,
  action: Write,
  revision: string | null,
): Promise<boolean> {
  const request = await command(ctx, action, revision);

  if (!request) return false;
  const calls: (() => Promise<boolean>)[] = [];

  const registry: ToolRegistry = {
    add(spec) {
      if (spec.name !== request.name || spec.annotations.readOnlyHint !== false) return;
      calls.push(async () => {
        const parsed = await spec.input["~standard"].validate(request.input);

        if (parsed.issues !== undefined) return false;
        const result = await spec.run(parsed.value);

        return result.isError !== true;
      });
    },
  };

  for (const register of planningTools) register(registry, ctx);

  return (await calls[0]?.()) ?? false;
}
