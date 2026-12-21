import type { EndurancePlanGuard, EndurancePlanRead } from "../db/endurance-plans";
import { findEndurancePlanByRequest, insertEndurancePlan } from "../db/endurance-plans";
import { endurancePlanContent } from "../domain/endurance-plan";
import type { EnduranceIssue, EnduranceSummary } from "../domain/endurance-recipe";
import { summarizeEnduranceRecipe } from "../domain/endurance-recipe";
import type {
  EndurancePlan,
  EndurancePlanCreate,
  EndurancePlanWrite,
} from "../endurance-plan-schemas";
import type { EnduranceRecipe } from "../endurance-recipe-schemas";
import { validationError } from "../http";
import type { ErrorBody } from "../types";
import { notFound } from "./training";

export type EndurancePlanResponse = EndurancePlan & Readonly<{ summary?: EnduranceSummary }>;

type Replay =
  | Readonly<{ kind: "none" }>
  | Readonly<{ kind: "replay"; plan: EndurancePlan }>
  | Readonly<{ kind: "reused"; id: string }>
  | Readonly<{ kind: "unsupported"; id: string; version: number }>;

export type CreateDraftResult =
  | Readonly<{ kind: "created"; plan: EndurancePlan }>
  | Readonly<{ kind: "conflict" }>
  | Exclude<Replay, Readonly<{ kind: "none" }>>;

/** Insert with client_request_id replay: same content is 200, different content is 409. */
export async function createEnduranceDraft(
  db: Readonly<D1Database>,
  userId: string,
  body: Readonly<EndurancePlanCreate>,
  nowIso: string,
  authorId: string | null = null,
): Promise<CreateDraftResult> {
  const write: EndurancePlanWrite = {
    planned_on: body.planned_on,
    title: body.title,
    notes: body.notes ?? null,
    recipe: body.recipe,
  };

  const requestId = body.client_request_id;

  if (requestId !== undefined) {
    const replay = replayOf(await findEndurancePlanByRequest(db, userId, requestId), write);

    if (replay.kind !== "none") return replay;
  }

  const created = await insertEndurancePlan(db, {
    id: crypto.randomUUID(),
    userId,
    authorId,
    clientRequestId: requestId ?? null,
    write,
    nowIso,
  });

  if (created !== undefined) return { kind: "created", plan: created };

  if (requestId === undefined) return { kind: "conflict" };

  const replay = replayOf(await findEndurancePlanByRequest(db, userId, requestId), write);

  return replay.kind === "none" ? { kind: "conflict" } : replay;
}

function replayOf(
  existing: EndurancePlanRead | undefined,
  write: Readonly<EndurancePlanWrite>,
): Replay {
  if (existing === undefined) return { kind: "none" };

  if (!existing.ok) return { kind: "unsupported", id: existing.id, version: existing.version };

  const same = endurancePlanContent(existing.plan) === endurancePlanContent(write);

  return same ? { kind: "replay", plan: existing.plan } : { kind: "reused", id: existing.plan.id };
}

/** The 400 body for a recipe that the T1 calculation refuses. */
export function issueRefusal(issue: Readonly<EnduranceIssue>): ErrorBody {
  return validationError("The recipe cannot be resolved.", [enduranceIssue(issue)]);
}

/** The T1 summary, or the 400 for a recipe that resolves to an issue. */
export function recipeRefusal(recipe: Readonly<EnduranceRecipe>): ErrorBody | undefined {
  const result = summarizeEnduranceRecipe(recipe);

  return result.ok ? undefined : issueRefusal(result.issue);
}

function enduranceIssue(issue: Readonly<EnduranceIssue>) {
  switch (issue.code) {
    case "too_many_steps":
      return { path: "recipe", message: "More than 300 resolved steps." };
    case "step_seconds_out_of_range":
      return {
        path: "recipe",
        message: "A resolved step lasts " + issue.seconds + " s; the limit is 36000 s.",
      };
    case "negative_pause":
      return {
        path: "recipe",
        message:
          "The send-off " +
          issue.send_off_s +
          " s is shorter than the " +
          issue.work_s +
          " s work step.",
      };
    case "invalid_step":
      return { path: "recipe", message: "A distance step needs a pace target." };
    default:
      return { path: "recipe", message: "The recipe cannot be resolved." };
  }
}

/** Single responses add the computed summary; the stored row never carries it. */
export function withSummary(plan: Readonly<EndurancePlan>): EndurancePlanResponse {
  const result = summarizeEnduranceRecipe(plan.recipe);

  return result.ok ? { ...plan, summary: result.summary } : plan;
}

/** The status and error a guarded write answers when it matched nothing. */
export type GuardRefusal = Readonly<{ status: 404 | 409; body: ErrorBody }>;

/** Why a guarded write matched nothing, as the route answers it. */
export function guardRefusal(id: string, guard: Readonly<EndurancePlanGuard>): GuardRefusal {
  if (guard.kind === "missing") return { status: 404, body: notFound("endurance plan") };

  if (guard.kind === "unsupported") {
    return { status: 409, body: unsupportedVersion(id, guard.version) };
  }

  return { status: 409, body: staleConflict(id, guard.revision) };
}

export function staleConflict(id: string, revision: number): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "The endurance draft changed since you read it. Reload it.",
      details: { id, reason: "stale", revision },
    },
  };
}

export function unsupportedVersion(id: string, version: number): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "This endurance draft uses a recipe version this Worker does not know.",
      details: { id, reason: "unsupported_recipe_version", version },
    },
  };
}

export function requestReused(id: string): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "client_request_id was already used with different content.",
      details: { id, reason: "request_id_reused" },
    },
  };
}
