import {
  createExecutionContext,
  createScheduledController,
  waitOnExecutionContext,
} from "cloudflare:test";
import { env } from "cloudflare:workers";
import { expect } from "vitest";
import { z } from "zod";

import type { PlanSchema } from "./plan-flow";
import { PlanListSchema } from "./plan-flow";
import { RunSchema } from "./program-flow";
import worker from "../src/index";
import { NOW, sendAt } from "./template-flow";

export type Run = z.infer<typeof RunSchema>;

export type Plan = z.infer<typeof PlanSchema>;

/** Optional start fields a test sets; program_id defaults to the beginner full-body program. */
export interface StartFields {
  readonly client_request_id?: string;
  readonly program_id?: string;
  readonly repeat_of?: string;
  readonly weekdays?: readonly number[];
  readonly progressive?: boolean;
  readonly start_weights?: readonly { readonly exercise_id: string; readonly weight_kg: number }[];
  readonly replace?: boolean;
}

export const BEGINNER = "ganzkoerper-einsteiger-3";

export function startBody(fields: Readonly<StartFields>): string {
  return JSON.stringify(
    fields.repeat_of === undefined ? { program_id: BEGINNER, ...fields } : fields,
  );
}

export async function startRun(
  token: string,
  fields: Readonly<StartFields>,
  now: number = NOW,
): Promise<Run> {
  const response = await sendAt(now, token, "POST", "/api/program-runs", startBody(fields));

  expect(response.status).toBe(201);

  return RunSchema.parse(await response.json());
}

export async function readRun(token: string, id: string, now: number = NOW): Promise<Run> {
  const response = await sendAt(now, token, "GET", "/api/program-runs/" + id);

  return RunSchema.parse(await response.json());
}

export async function runPlans(token: string, runId: string, now: number = NOW): Promise<Plan[]> {
  const response = await sendAt(now, token, "GET", "/api/plans");
  const plans: Plan[] = [];

  for (const plan of PlanListSchema.parse(await response.json()).plans)
    if (plan.program_run_id === runId) plans.push(plan);

  return plans;
}

/** planned_on, program_session, title, and status of each plan, for compact assertions. */
export function slots(
  plans: readonly {
    readonly planned_on: string;
    readonly program_session: number | null;
    readonly title: string;
    readonly status: string;
  }[],
): string[] {
  const list: string[] = [];

  for (const plan of plans)
    list.push(
      plan.planned_on + " " + String(plan.program_session) + " " + plan.title + " " + plan.status,
    );

  return list;
}

/** A strength session at the given weight, 3 × 5 for each exercise id. */
export async function logSession(
  token: string,
  performedOn: string,
  exerciseIds: readonly string[],
  weightKg: number,
): Promise<string> {
  const exercises = exerciseIds.map((id) => ({
    exercise_id: id,
    sets: [1, 2, 3].map(() => ({ reps: 5, weight_kg: weightKg })),
  }));

  const json = JSON.stringify({ type: "strength", performed_on: performedOn, exercises });
  const response = await sendAt(NOW, token, "POST", "/api/sessions", json);

  return z.object({ id: z.string() }).parse(await response.json()).id;
}

export function finishPlan(
  token: string,
  planId: string,
  sessionId: string | null,
  now: number = NOW,
): Promise<Response> {
  const json = JSON.stringify({ status: "done", session_id: sessionId });

  return sendAt(now, token, "PATCH", "/api/plans/" + planId, json);
}

export async function runCron(scheduledTime: number): Promise<void> {
  const context = createExecutionContext();
  const controller = createScheduledController({ scheduledTime, cron: "0 3 * * *" });

  await worker.scheduled(controller, env, context);
  await waitOnExecutionContext(context);
}

/** A PATCH of the run, with the run JSON it answers. */
export async function patchRun(token: string, id: string, json: string): Promise<Run> {
  const response = await sendAt(NOW, token, "PATCH", "/api/program-runs/" + id, json);

  return RunSchema.parse(await response.json());
}
