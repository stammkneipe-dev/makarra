import type { EndurancePlanChange } from "../db/endurance-plans";
import {
  authoredEnduranceGuard,
  deleteAuthoredEndurancePlan,
  findAuthoredEndurancePlan,
  listAuthoredEndurancePlans,
  updateAuthoredEndurancePlan,
  type AuthoredEnduranceGuard,
} from "../db/trainer-endurance";
import type {
  EndurancePlan,
  EndurancePlanCreate,
  EndurancePlanUpdate,
  EndurancePlanWrite,
} from "../endurance-plan-schemas";
import type { ErrorBody } from "../error-types";
import { unavailableBody } from "../http";
import type { IdentityGate } from "../identity-gate";
import { summarizeEnduranceRecipe, type EnduranceSummary } from "../domain/endurance-recipe";
import type { EnduranceRecipe } from "../endurance-recipe-schemas";
import { ownerAccess } from "../shares";
import {
  createEnduranceDraft,
  issueRefusal,
  requestReused,
  recipeRefusal,
  staleConflict,
  unsupportedVersion,
  withSummary,
  type EndurancePlanResponse,
} from "./endurance-plans";

export type TrainerEnduranceCommand =
  | Readonly<{ kind: "list"; from: string | null; to: string | null }>
  | Readonly<{ kind: "create"; body: EndurancePlanCreate }>
  | Readonly<{ kind: "read"; id: string }>
  | Readonly<{ kind: "update"; id: string; body: EndurancePlanUpdate }>
  | Readonly<{ kind: "delete"; id: string; revision: number }>
  | Readonly<{ kind: "preview"; recipe: EnduranceRecipe }>;

export type TrainerEnduranceContext = Readonly<{
  db: Readonly<D1Database>;
  gate: IdentityGate;
  /** The logged-in trainer. */
  userId: string;
  nowIso: string;
}>;

export type TrainerEnduranceValue =
  | Readonly<{ kind: "list"; plans: readonly EndurancePlan[] }>
  | Readonly<{ kind: "plan"; plan: EndurancePlanResponse }>
  | Readonly<{ kind: "deleted"; id: string }>
  | Readonly<{ kind: "summary"; summary: EnduranceSummary }>;

export type TrainerEnduranceResult =
  | Readonly<{ ok: true; status: 200 | 201; value: TrainerEnduranceValue }>
  | Readonly<{ ok: false; status: 400 | 404 | 409 | 503; body: ErrorBody }>;

const missing: TrainerEnduranceResult = {
  ok: false,
  status: 404,
  body: { error: { code: "not_found", message: "No such endurance plan." } },
};

const unavailable: TrainerEnduranceResult = { ok: false, status: 503, body: unavailableBody() };

function writeOf(body: Readonly<EndurancePlanCreate | EndurancePlanUpdate>): EndurancePlanWrite {
  return {
    planned_on: body.planned_on,
    title: body.title,
    notes: body.notes ?? null,
    recipe: body.recipe,
  };
}

function startedRefusal(id: string): TrainerEnduranceResult {
  return {
    ok: false,
    status: 409,
    body: {
      error: {
        code: "conflict",
        message: "This endurance draft has started and can no longer be edited.",
        details: { id, reason: "started" },
      },
    },
  };
}

/** The refusal for a guarded trainer write that matched nothing. */
function guardRefusal(id: string, guard: Readonly<AuthoredEnduranceGuard>): TrainerEnduranceResult {
  if (guard.kind === "missing") return missing;

  if (guard.kind === "started") return startedRefusal(id);

  if (guard.kind === "unsupported")
    return { ok: false, status: 409, body: unsupportedVersion(id, guard.version) };

  return { ok: false, status: 409, body: staleConflict(id, guard.revision) };
}

async function create(
  context: Readonly<TrainerEnduranceContext>,
  owner: string,
  body: Readonly<EndurancePlanCreate>,
): Promise<TrainerEnduranceResult> {
  const refusal = recipeRefusal(body.recipe);

  if (refusal !== undefined) return { ok: false, status: 400, body: refusal };

  const result = await createEnduranceDraft(
    context.db,
    owner,
    body,
    context.nowIso,
    context.userId,
  );

  if (result.kind === "created")
    return { ok: true, status: 201, value: { kind: "plan", plan: withSummary(result.plan) } };

  if (result.kind === "replay")
    return { ok: true, status: 200, value: { kind: "plan", plan: withSummary(result.plan) } };

  if (result.kind === "reused") return { ok: false, status: 409, body: requestReused(result.id) };

  if (result.kind === "unsupported")
    return { ok: false, status: 409, body: unsupportedVersion(result.id, result.version) };

  return missing;
}

async function read(
  context: Readonly<TrainerEnduranceContext>,
  owner: string,
  id: string,
): Promise<TrainerEnduranceResult> {
  const plan = await findAuthoredEndurancePlan(context.db, id, owner, context.userId);

  if (plan === undefined) return missing;

  return plan.ok
    ? { ok: true, status: 200, value: { kind: "plan", plan: withSummary(plan.plan) } }
    : { ok: false, status: 409, body: unsupportedVersion(plan.id, plan.version) };
}

async function update(
  context: Readonly<TrainerEnduranceContext>,
  owner: string,
  id: string,
  body: Readonly<EndurancePlanUpdate>,
): Promise<TrainerEnduranceResult> {
  const refusal = recipeRefusal(body.recipe);

  if (refusal !== undefined) return { ok: false, status: 400, body: refusal };

  const change: EndurancePlanChange = {
    id,
    userId: owner,
    revision: body.revision,
    write: writeOf(body),
    nowIso: context.nowIso,
  };

  const updated = await updateAuthoredEndurancePlan(context.db, change, context.userId);

  if (updated !== undefined)
    return { ok: true, status: 200, value: { kind: "plan", plan: withSummary(updated) } };

  return guardRefusal(id, await authoredEnduranceGuard(context.db, id, owner, context.userId));
}

async function remove(
  context: Readonly<TrainerEnduranceContext>,
  owner: string,
  id: string,
  revision: number,
): Promise<TrainerEnduranceResult> {
  const deleted = await deleteAuthoredEndurancePlan(
    context.db,
    id,
    owner,
    context.userId,
    revision,
  );

  if (deleted) return { ok: true, status: 200, value: { kind: "deleted", id } };

  return guardRefusal(id, await authoredEnduranceGuard(context.db, id, owner, context.userId));
}

/**
 * Trainer access to one athlete's endurance drafts (triathlon plan 7.2): the existing plans grant
 * decides, a denial is a 404 and a gate outage a 503. Only the trainer's own unstarted drafts are
 * listed or changed; the athlete keeps owning them.
 */
export async function trainerEndurancePlans(
  context: Readonly<TrainerEnduranceContext>,
  owner: string,
  command: Readonly<TrainerEnduranceCommand>,
): Promise<TrainerEnduranceResult> {
  if (context.userId === owner) return missing;

  const access = await ownerAccess(context.gate, context.userId, owner, "plans");

  if (access === "unavailable") return unavailable;

  if (access !== "allowed") return missing;

  if (command.kind === "list") {
    const plans = await listAuthoredEndurancePlans(
      context.db,
      owner,
      context.userId,
      command.from,
      command.to,
    );

    return {
      ok: true,
      status: 200,
      value: { kind: "list", plans: plans.map((plan) => withSummary(plan)) },
    };
  }

  if (command.kind === "create") return create(context, owner, command.body);

  if (command.kind === "read") return read(context, owner, command.id);

  if (command.kind === "preview") {
    const result = summarizeEnduranceRecipe(command.recipe);

    return result.ok
      ? { ok: true, status: 200, value: { kind: "summary", summary: result.summary } }
      : { ok: false, status: 400, body: issueRefusal(result.issue) };
  }

  if (command.kind === "update") return update(context, owner, command.id, command.body);

  return remove(context, owner, command.id, command.revision);
}
