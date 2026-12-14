import { env } from "cloudflare:workers";
import { expect } from "vitest";
import { z } from "zod";
import { createApp } from "../src/app";
import { send, SessionSchema } from "./training-flow";

export const BodyweightSchema = z.strictObject({
  id: z.string(),
  measured_on: z.string(),
  weight_kg: z.number(),
  notes: z.string().nullable(),
  created_at: z.string(),
});

export const BodyweightListSchema = z.strictObject({ entries: z.array(BodyweightSchema) });

export const ProfileSchema = z.strictObject({
  display_name: z.string(),
  height_cm: z.number().nullable(),
  weekly_strength_target: z.number(),
  bar_weight_kg: z.number(),
  enabled_plates_kg: z.array(z.number()),
  plate_colors: z.record(z.string(), z.string()),
  latest_bodyweight: z.strictObject({ measured_on: z.string(), weight_kg: z.number() }).nullable(),
});

export const WeeksSchema = z.strictObject({
  target: z.number(),
  weeks: z.array(
    z.strictObject({
      week_start: z.string(),
      week_end: z.string(),
      strength_sessions: z.number(),
      bike_sessions: z.number(),
      swim_sessions: z.number(),
      swim_minutes: z.number(),
      swim_distance_m: z.number(),
      met_target: z.boolean(),
    }),
  ),
});

const TrendPointSchema = z.strictObject({
  id: z.string(),
  measured_on: z.string(),
  weight_kg: z.number(),
  notes: z.string().nullable(),
});

export const TrendSchema = z.strictObject({
  from: z.string(),
  to: z.string(),
  points: z.array(TrendPointSchema),
  latest: TrendPointSchema.nullable(),
  delta_kg: z.number().nullable(),
  window_delta_kg: z.number().nullable(),
  slope_kg_per_week: z.number().nullable(),
});

export const ConflictSchema = z.object({
  error: z.object({ code: z.literal("conflict"), details: z.object({ id: z.string() }) }),
});

export const ExportSchema = z.strictObject({
  user: z.strictObject({ id: z.string(), email: z.string(), created_at: z.string() }),
  profile: ProfileSchema,
  identities: z.array(
    z.strictObject({ issuer: z.string(), subject: z.string(), email: z.string().nullable() }),
  ),
  exercises: z.array(z.object({ id: z.string(), user_id: z.string().nullable() })),
  sessions: z.array(SessionSchema),
  bodyweight: z.array(BodyweightSchema),
  plans: z.array(z.object({ id: z.string(), planned_on: z.string() })),
  templates: z.array(z.object({ id: z.string(), title: z.string() })),
  programs: z.array(z.object({ id: z.string(), builtin: z.literal(false) })),
  program_runs: z.array(z.object({ id: z.string(), status: z.string() })),
  exercise_settings: z.array(
    z.strictObject({
      exercise_id: z.string(),
      settings: z.array(z.strictObject({ label: z.string(), value: z.string() })),
      updated_at: z.string().nullable(),
    }),
  ),
});

const BASE = "http://localhost:8787";

/** GET through an app whose clock is pinned, so Berlin "today" is fixed. */
export function getAt(now: number, token: string, path: string): Promise<Response> {
  const headers = new Headers({ Authorization: "Bearer " + token });

  return createApp(() => now).fetch(new Request(BASE + path, { headers }), env);
}

export async function weighIn(
  token: string,
  measuredOn: string,
  weightKg: number,
): Promise<z.infer<typeof BodyweightSchema>> {
  const body = JSON.stringify({ measured_on: measuredOn, weight_kg: weightKg });
  const response = await send(token, "POST", "/api/bodyweight", body);
  expect(response.status).toBe(201);

  return BodyweightSchema.parse(await response.json());
}
