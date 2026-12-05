import { env } from "cloudflare:workers";
import { z } from "zod";
import { createApp } from "../src/app";
import { PlanListSchema } from "./plan-flow";
import { GLOBAL_EXERCISE_ID } from "./training-flow";

const TemplateSetSchema = z.strictObject({
  id: z.string(),
  set_number: z.number(),
  reps: z.number(),
  weight_kg: z.number().nullable(),
  rest_seconds: z.number(),
  duration_s: z.number().nullable(),
  distance_m: z.number().nullable(),
  level: z.number().nullable(),
  warmup: z.boolean(),
});

export const TemplateSchema = z.strictObject({
  id: z.string(),
  client_request_id: z.string().nullable(),
  title: z.string(),
  notes: z.string().nullable(),
  weekdays: z.array(z.number()),
  weights: z.enum(["progressive", "fixed"]),
  paused: z.boolean(),
  exercises: z.array(
    z.strictObject({
      id: z.string(),
      exercise_id: z.string(),
      exercise_name: z.string(),
      exercise_name_de: z.string().nullable(),
      exercise_display_name: z.string(),
      exercise_measure: z.enum(["reps", "time"]),
      position: z.number(),
      notes: z.string().nullable(),
      superset: z.number().nullable(),
      warmup_sets: z.array(TemplateSetSchema),
      sets: z.array(TemplateSetSchema),
    }),
  ),
  created_at: z.string(),
  updated_at: z.string(),
});

export const TemplateListSchema = z.strictObject({ templates: z.array(TemplateSchema) });

// Wednesday 2026-12-02, 13:00 in Berlin. The routine horizon runs to Tuesday 2026-12-08.
export const NOW = Date.UTC(2026, 11, 2, 12);

const BASE = "http://localhost:8787";

/** Any request through an app whose clock is pinned, so Berlin "today" is fixed. */
export function sendAt(
  now: number,
  token: string,
  method: string,
  path: string,
  json?: string,
): Promise<Response> {
  const headers = new Headers({ Authorization: "Bearer " + token });

  if (json !== undefined) headers.set("content-type", "application/json");

  const init = json === undefined ? { method, headers } : { method, headers, body: json };

  return createApp(() => now).fetch(new Request(BASE + path, init), env);
}

/** Optional template fields a test sets on top of the defaults. */
export interface TemplateFields {
  readonly client_request_id?: string;
  readonly title?: string;
  readonly weekdays?: readonly number[];
  readonly weights?: "progressive" | "fixed";
  readonly paused?: boolean;
}

/** Two sets of 8 at 50 kg on the global exercise. */
export function templateBody(fields: TemplateFields): string {
  return JSON.stringify({
    title: "Beine",
    exercises: [
      {
        exercise_id: GLOBAL_EXERCISE_ID,
        sets: [
          { reps: 8, weight_kg: 50 },
          { reps: 8, weight_kg: 50 },
        ],
      },
    ],
    ...fields,
  });
}

export async function createTemplate(
  token: string,
  fields: TemplateFields,
): Promise<z.infer<typeof TemplateSchema>> {
  const response = await sendAt(NOW, token, "POST", "/api/templates", templateBody(fields));

  return TemplateSchema.parse(await response.json());
}

export async function plansOf(token: string): Promise<z.infer<typeof PlanListSchema>["plans"]> {
  const response = await sendAt(NOW, token, "GET", "/api/plans");

  return PlanListSchema.parse(await response.json()).plans;
}

export async function planDates(token: string): Promise<string[]> {
  const dates: string[] = [];

  for (const plan of await plansOf(token)) dates.push(plan.planned_on);

  return dates;
}
