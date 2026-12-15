import { z } from "zod";
import { coachPlans } from "../services/coach-plans";
import { listShares } from "../shares";
import { planSummary, type PlanSummaryInput } from "./plan-support";
import {
  type ToolContext,
  type ToolRegistry,
  toolResult,
  toolError,
  READ_ONLY,
  plural,
} from "./tool-kit";

export { ownerInput } from "./owner";

type ListQuery = Extract<Parameters<typeof coachPlans>[2], { kind: "list" }>["query"];

/** One athlete's plans, summarized like the caller's own list. */
export async function athletePlanList(
  context: ToolContext,
  owner: string,
  query: ListQuery,
  detail: boolean,
) {
  const result = await coachPlans(context, owner, { kind: "list", query });

  if (!result.ok) return toolError(result.code, result.message);

  if ("plans" in result.value) {
    const plans = result.value.plans;

    return toolResult(plural(plans.length, "plan", "plans") + ".", {
      plans: detail ? plans : plans.map((plan: PlanSummaryInput) => planSummary(plan)),
    });
  }

  return toolError("unavailable", "The identity service returned no plan list.");
}

export async function athletePlan(
  context: ToolContext,
  owner: string,
  command: Parameters<typeof coachPlans>[2],
) {
  const result = await coachPlans(context, owner, command);

  return result.ok
    ? toolResult("Athlete plan request completed.", { ...result.value })
    : toolError(result.code, result.message);
}

export function athletesTool(registry: ToolRegistry, context: ToolContext) {
  registry.add({
    name: "list_athletes",
    title: "List athletes",
    description: "Incoming grants. Pass user_id as owner; plans covers only plans you authored.",
    annotations: READ_ONLY,
    input: z.strictObject({}),
    run: async () => {
      const shares = await listShares(context.db, context.gate, context.userId);

      return shares.kind === "ok"
        ? toolResult("Athletes and permissions.", { athletes: shares.value.incoming })
        : toolError("unavailable", "Identity service unavailable.");
    },
  });
}
