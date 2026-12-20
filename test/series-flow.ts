import { z } from "zod";

import { NOW, sendAt } from "./template-flow";

export const SeriesEntrySchema = z.object({
  plan_id: z.string(),
  action: z.enum(["move", "edit", "skip", "keep"]),
  reason: z.string(),
  from_on: z.string(),
  to_on: z.string(),
  from_weekday: z.number(),
  to_weekday: z.number(),
  title: z.string(),
  program_session: z.number().nullable(),
});

export const SeriesPreviewSchema = z.object({
  preview: z.object({
    source: z.object({
      kind: z.enum(["routine", "program"]),
      id: z.string(),
      title: z.string(),
    }),
    week_start: z.string().nullable(),
    skip_plan_ids: z.array(z.string()),
    revision: z.string(),
    today: z.string(),
    entries: z.array(SeriesEntrySchema),
    creates: z.array(
      z.object({
        planned_on: z.string(),
        origin_weekday: z.number(),
        title: z.string(),
        program_session: z.number().nullable(),
      }),
    ),
    conflicts: z.array(
      z.object({
        plan_id: z.string(),
        reason: z.string(),
        target_on: z.string(),
        occupied_by: z.string().nullable(),
      }),
    ),
    summary: z.object({
      move: z.number(),
      edit: z.number(),
      skip: z.number(),
      keep: z.number(),
      create: z.number(),
      conflicts: z.number(),
    }),
  }),
});

export type SeriesPreviewResponse = z.infer<typeof SeriesPreviewSchema>["preview"];

export const SeriesAppliedSchema = z.object({
  applied: z.object({
    revision: z.string(),
    moved: z.array(z.object({ plan_id: z.string(), from_on: z.string(), to_on: z.string() })),
    edited: z.array(z.object({ plan_id: z.string() })),
    skipped: z.array(z.object({ plan_id: z.string() })),
    kept: z.array(z.object({ plan_id: z.string(), reason: z.string() })),
    created: z.array(z.object({ plan_id: z.string(), planned_on: z.string() })),
    source_updated_at: z.string(),
  }),
});

export const ConflictReasonSchema = z.object({
  error: z.object({
    code: z.literal("conflict"),
    details: z.object({ reason: z.string() }).optional(),
  }),
});

type SeriesExercise = {
  readonly exercise_id: string;
  readonly sets: readonly {
    readonly reps: number;
    readonly weight_kg?: number;
    readonly rest_seconds?: number;
  }[];
};

export type SeriesBody = {
  readonly source:
    | { readonly kind: "routine"; readonly template_id: string }
    | { readonly kind: "program"; readonly program_run_id: string };
  readonly change:
    | { readonly kind: "weekdays"; readonly weekdays: readonly number[] }
    | {
        readonly kind: "exercises";
        readonly plan_id: string;
        readonly exercises: readonly SeriesExercise[];
      };
  readonly week_start?: string;
  readonly skip_plan_ids?: readonly string[];
  readonly revision?: string;
};

export async function previewSeries(
  token: string,
  body: SeriesBody,
): Promise<SeriesPreviewResponse> {
  const response = await sendAt(
    NOW,
    token,
    "POST",
    "/api/plan-series/preview",
    JSON.stringify(body),
  );

  if (!response.ok) throw new Error(await response.text());

  return SeriesPreviewSchema.parse(await response.json()).preview;
}

export function applySeries(token: string, body: SeriesBody): Promise<Response> {
  return sendAt(NOW, token, "POST", "/api/plan-series/apply", JSON.stringify(body));
}

export async function applyOk(
  token: string,
  body: SeriesBody,
): Promise<z.infer<typeof SeriesAppliedSchema>["applied"]> {
  const response = await applySeries(token, body);

  if (!response.ok) throw new Error(await response.text());

  return SeriesAppliedSchema.parse(await response.json()).applied;
}

export function reasonOf(body: {
  readonly error: { readonly details?: { readonly reason?: string } };
}): string {
  return body.error.details?.reason ?? "";
}
