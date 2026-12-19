import type { z } from "zod";
import type { PlanEvent } from "../db/program-advance";
import { planChanged } from "../db/program-advance";
import { findProgram } from "../db/programs";
import type { RunSource, RunStart } from "../db/program-run-start";
import { programSource, repeatSource, startRun } from "../db/program-run-start";
import { activeRunId, findRun, findRunByRequest } from "../db/program-runs";
import { berlinToday } from "../domain/dates";
import type { programRunCreateSchema } from "../program-schemas";
import type { ProgramRun } from "../program-types";
import type { ErrorBody } from "../types";
import type { Clock, Locale } from "./training";
import { notFound } from "./training";

type RunCreate = z.infer<typeof programRunCreateSchema>;

export type StartedRun =
  | { readonly ok: true; readonly replay: boolean; readonly run: ProgramRun | undefined }
  | { readonly ok: false; readonly status: 404 | 409; readonly body: ErrorBody };

export function activeConflict(id: string): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "Another program is running. Send replace: true to end it.",
      details: { id, reason: "active_run" },
    },
  };
}

async function sourceOf(
  db: Readonly<D1Database>,
  body: Readonly<RunCreate>,
  userId: string,
  locale: Locale,
): Promise<RunSource | undefined> {
  if (body.repeat_of !== undefined) return repeatSource(db, body.repeat_of, userId, locale);

  const program = await findProgram(db, body.program_id ?? "", userId, locale);

  return program === undefined ? undefined : programSource(program);
}

/**
 * POST /api/program-runs and start_program: replay, source, the one-active-run rule, start, and
 * the plans of the next 7 days. A start that races another fails on the partial unique index and
 * answers the same 409.
 */
export async function startProgramRun(
  db: Readonly<D1Database>,
  body: Readonly<RunCreate>,
  userId: string,
  clock: Clock,
  locale: Locale,
  expectedActive?: string | null,
): Promise<StartedRun> {
  const now = clock();
  const today = berlinToday(now);
  const requestId = body.client_request_id;

  const replay =
    requestId === undefined
      ? undefined
      : await findRunByRequest(db, requestId, userId, today, locale);

  if (replay !== undefined) return { ok: true, replay: true, run: replay };

  const source = await sourceOf(db, body, userId, locale);

  if (source === undefined)
    return {
      ok: false,
      status: 404,
      body: notFound(body.repeat_of === undefined ? "program" : "run"),
    };

  const active = await activeRunId(db, userId, locale);

  if (expectedActive !== undefined && expectedActive !== (active ?? null))
    return { ok: false, status: 409, body: activeConflict(active ?? "") };

  if (active !== undefined && body.replace !== true)
    return { ok: false, status: 409, body: activeConflict(active) };

  const start = runStart(body, userId, active, now, locale);

  try {
    await startRun(db, source, start);
  } catch (error) {
    const winner = await activeRunId(db, userId, locale);

    if (winner === undefined || winner === start.id) throw error;

    return { ok: false, status: 409, body: activeConflict(winner) };
  }

  return { ok: true, replay: false, run: await findRun(db, start.id, userId, today, locale) };
}

function runStart(
  body: Readonly<RunCreate>,
  userId: string,
  replaceRunId: string | undefined,
  now: number,
  locale: Locale,
): RunStart {
  return {
    id: crypto.randomUUID(),
    userId,
    clientRequestId: body.client_request_id ?? null,
    weekdays: body.weekdays ?? [],
    progressive: body.progressive ?? true,
    startWeights: body.start_weights ?? [],
    replaceRunId,
    today: berlinToday(now),
    nowIso: new Date(now).toISOString(),
    locale,
  };
}

/** After PATCH or DELETE of a plan that belongs to a program run: count it or re-plan the run. */
export async function afterProgramPlan(
  db: Readonly<D1Database>,
  plan: { readonly id: string; readonly program_run_id: string | null },
  change: {
    readonly status: PlanEvent["status"];
    readonly sessionId: string | null;
    readonly swapped?: readonly string[] | undefined;
  },
  userId: string,
  clock: Clock,
  locale: Locale,
): Promise<void> {
  if (plan.program_run_id === null) return;

  const now = clock();

  await planChanged(db, {
    userId,
    planId: plan.id,
    runId: plan.program_run_id,
    status: change.status,
    sessionId: change.sessionId,
    swapped: change.swapped ?? [],
    today: berlinToday(now),
    nowIso: new Date(now).toISOString(),
    locale,
  });
}
