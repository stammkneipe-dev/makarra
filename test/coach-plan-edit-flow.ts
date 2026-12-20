import { z } from "zod";
import { coachTools } from "../src/mcp/ai-tools";
import type { ToolContext } from "../src/mcp/tool-kit";
import { planBody } from "./plan-flow";
import { send } from "./training-flow";

export const tokenOf = (value: { readonly token: string } | null) => z.string().parse(value?.token);

export async function createWorkout(token: string, date: string) {
  const response = await send(token, "POST", "/api/plans", planBody(date));

  return z.object({ id: z.string(), title: z.string() }).parse(await response.json());
}

export type ProposedExercise = {
  readonly exercise_id: string;
  readonly sets: readonly {
    readonly reps?: number;
    readonly weight_kg?: number;
    readonly rest_seconds?: number;
  }[];
};

export type SeriesRequest = {
  readonly source: { readonly kind: "program"; readonly program_run_id: string };
  readonly change:
    | { readonly kind: "weekdays"; readonly weekdays: readonly number[] }
    | {
        readonly kind: "exercises";
        readonly plan_id: string;
        readonly exercises: readonly ProposedExercise[];
      };
  readonly week_start?: string;
  readonly skip_plan_ids?: readonly string[];
};

export async function readDays(token: string, runId: string): Promise<number[]> {
  const response = await send(token, "GET", "/api/program-runs/" + runId);

  return z.object({ weekdays: z.array(z.number()) }).parse(await response.json()).weekdays;
}

export async function firstPlanInWeek(token: string, from: string, to: string): Promise<string> {
  const response = await send(token, "GET", "/api/plans");

  const plans = z
    .object({ plans: z.array(z.object({ id: z.string(), planned_on: z.string() })) })
    .parse(await response.json()).plans;

  return z
    .string()
    .parse(plans.find((plan) => plan.planned_on >= from && plan.planned_on <= to)?.id);
}

const PreviewSchema = z.object({
  revision: z.string(),
  conflicts: z.array(z.json()),
  source: z.object({ title: z.string() }),
  summary: z.object({ move: z.number(), edit: z.number(), skip: z.number() }),
  entries: z.array(
    z.object({
      plan_id: z.string(),
      action: z.string(),
      from_on: z.string(),
      to_on: z.string(),
    }),
  ),
});

export async function preview(ctx: ToolContext, body: SeriesRequest) {
  const spec = coachTools(ctx).get("preview_plan_series");
  const result = await spec?.call(JSON.stringify(body));

  return PreviewSchema.parse(result?.structuredContent);
}

export async function planDate(token: string, id: string): Promise<string> {
  const response = await send(token, "GET", "/api/plans/" + id);

  return z.object({ planned_on: z.string() }).parse(await response.json()).planned_on;
}
