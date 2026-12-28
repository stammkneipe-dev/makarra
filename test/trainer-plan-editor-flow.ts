import { expect } from "vitest";
import { z } from "zod";

import { addDays, berlinToday, isoWeekStart } from "../src/domain/dates";

import { appFetch, loginSessionCookie } from "./auth-flow";
import { shareUser } from "./share-flow";
import { send } from "./training-flow";

export const origin = "http://localhost:8787";
export const squat = "barbell-squat";
export const bench = "barbell-bench-press-medium-grip";

export const PlanView = z.object({
  id: z.string(),
  title: z.string(),
  planned_on: z.string(),
  notes: z.string().nullable(),
  updated_at: z.string(),
  started_at: z.string().nullable(),
  exercises: z
    .array(
      z
        .object({
          exercise_id: z.string(),
          position: z.number(),
          sets: z
            .array(
              z
                .object({
                  set_number: z.number(),
                  reps: z.number(),
                  weight_kg: z.number().nullable(),
                  rest_seconds: z.number(),
                })
                .readonly(),
            )
            .readonly(),
        })
        .readonly(),
    )
    .readonly(),
});

export const EditorReply = z.object({
  ok: z.literal(true),
  plan: PlanView,
  redirect: z.string(),
});

export const EditorError = z.object({
  ok: z.literal(false),
  error: z.object({
    code: z.string(),
    message: z.string(),
    details: z.looseObject({}).optional(),
  }),
  submitted: z.record(z.string(), z.string()),
});

export function browser(
  cookie: string,
  path: string,
  method = "GET",
  body = "",
): Promise<Response> {
  const headers = {
    Cookie: cookie,
    Origin: origin,
    "Content-Type": body.startsWith("{") ? "application/json" : "application/x-www-form-urlencoded",
  };

  return appFetch(path, body === "" ? { headers, method } : { headers, method, body });
}

export function form(
  cookie: string,
  path: string,
  fields: Readonly<Record<string, string>>,
  json = true,
): Promise<Response> {
  const headers = {
    Cookie: cookie,
    Origin: origin,
    "Content-Type": "application/x-www-form-urlencoded",
  };

  return appFetch(path, {
    method: "POST",
    headers: json ? { ...headers, Accept: "application/json" } : headers,
    body: new URLSearchParams(fields).toString(),
  });
}

export async function person(subject: string) {
  const user = await shareUser(subject);
  const cookie = await loginSessionCookie({ subject, email: subject + "@example.com" });

  return { ...user, cookie };
}

export async function linked(prefix: string, resources: readonly string[] = ["plans"]) {
  const trainer = await person(prefix + "-trainer");
  const athlete = await person(prefix + "-athlete");

  const response = await browser(
    trainer.cookie,
    "/api/shares/requests",
    "POST",
    JSON.stringify({ resources }),
  );

  expect(response.status).toBe(201);

  const link = z.object({ url: z.string() }).parse(await response.json());
  const code = new URL(link.url).searchParams.get("code") ?? "";
  const path = "/api/shares/requests/" + code;

  const accepted = await browser(
    athlete.cookie,
    path + "/accept",
    "POST",
    JSON.stringify({ resources }),
  );

  expect(accepted.status).toBe(204);

  return { trainer, athlete, detail: "/trainer/" + athlete.userId, path };
}

/** Next ISO week's Monday: always today or later, and Monday–Friday stay in one week. */
export function planMonday(): string {
  return addDays(isoWeekStart(berlinToday(Date.now())), 7);
}

export function planDay(offset: number): string {
  return addDays(planMonday(), offset);
}

export function planDefinition() {
  return {
    planned_on: planDay(0),
    title: "Push A",
    notes: "Schulter warm",
    exercises: [
      {
        exercise_id: squat,
        sets: [
          { reps: 8, weight_kg: 60 },
          { reps: 8, weight_kg: 62.5 },
          { reps: 10, rest_seconds: 180 },
        ],
      },
      {
        exercise_id: bench,
        sets: [
          { reps: 5, weight_kg: 80, rest_seconds: 120 },
          { reps: 5, weight_kg: 82.5 },
        ],
      },
    ],
  };
}

export async function createFromEditor(cookie: string, detail: string, definition: string) {
  const response = await form(cookie, detail + "/plans", { definition });

  expect(response.status).toBe(201);
  const reply = EditorReply.parse(await response.json());

  expect(reply.redirect).toBe(detail);

  return reply.plan;
}

export async function athletePlan(token: string, id: string) {
  const response = await send(token, "GET", "/api/plans/" + id);

  expect(response.status).toBe(200);

  return PlanView.parse(await response.json());
}
