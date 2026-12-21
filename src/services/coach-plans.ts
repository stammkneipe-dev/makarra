import { sha256Hex } from "../auth";
import { changeAuthoredPlan } from "../db/coach-plans";
import { findPlan, findPlanByRequest, insertPlan, listPlans } from "../db/plans";
import type { Locale } from "../domain/locale";
import type { CoachPatch, CoachPlanEdit, PlanCreate, PlanListQuery } from "../plan-schemas";
import { ownerAccess } from "../shares";
import { berlinToday } from "../domain/dates";
import { moveRefusal } from "./plan-moves";
import { patchPlan } from "./plan-patch";
import { preparePlan } from "./plans";

type Plan = NonNullable<Awaited<ReturnType<typeof findPlan>>>;

interface Coach {
  readonly userId: string;
  readonly gate: Parameters<typeof ownerAccess>[0];
  readonly db: Readonly<D1Database>;
  readonly locale: Locale;
  /** Berlin today; REST passes the request clock, MCP falls back to the real day. */
  readonly today?: string;
  /** The request clock for revisions; falls back to the real time. */
  readonly now?: () => number;
}

type Command =
  | { readonly kind: "list"; readonly query: Readonly<PlanListQuery> }
  | { readonly kind: "create"; readonly body: PlanCreate }
  | {
      readonly kind: "patch";
      readonly id: string;
      readonly patch: Readonly<CoachPatch>;
    }
  | {
      readonly kind: "replace";
      readonly id: string;
      readonly patch: Readonly<CoachPlanEdit>;
    }
  | { readonly kind: "delete"; readonly id: string };

const missing = { ok: false, status: 404, code: "not_found", message: "No such plan." } as const;

async function create(context: Coach, owner: string, body: Readonly<PlanCreate>) {
  const { db, userId, locale } = context;

  const key =
    body.client_request_id === undefined
      ? null
      : await sha256Hex(JSON.stringify([userId, body.client_request_id]));

  if (key !== null) {
    const replay = await findPlanByRequest(db, key, owner, locale);

    if (replay !== undefined)
      return replay.created_by_user_id === userId ? success(replay, 200) : missing;
  }

  // Only catalog exercises: never probe an athlete's private exercises by id.
  const prepared = await preparePlan(db, body, "", owner);

  if (!prepared.ok)
    return {
      ok: false,
      status: prepared.status,
      code: prepared.body.error.code,
      message: prepared.body.error.message,
    } as const;
  await insertPlan(db, { ...prepared.plan, userId: owner, author: userId, clientRequestId: key });
  const plan = await findPlan(db, prepared.plan.id, owner, locale);

  return plan === undefined ? missing : success(plan, 201);
}

type PlanView<T> = { readonly [K in keyof T]: PlanView<T[K]> };

function success(plan: PlanView<Plan>, status: 200 | 201) {
  return { ok: true, status, value: { ...plan, session_id: null } } as const;
}

const unavailable = {
  ok: false,
  status: 503,
  code: "unavailable",
  message: "Identity service unavailable.",
} as const;

async function refusedMove(
  context: Readonly<Coach>,
  owner: string,
  command: Extract<Command, { readonly kind: "patch" }>,
) {
  if (command.patch.planned_on === undefined) return null;

  const { db, userId, locale } = context;
  const plan = await findPlan(db, command.id, owner, locale);

  if (plan === undefined || plan.created_by_user_id !== userId || plan.status !== "planned")
    return missing;

  const refused = await moveRefusal(
    db,
    plan,
    command.patch.planned_on,
    context.today ?? berlinToday(Date.now()),
  );

  return refused === undefined
    ? null
    : ({
        ok: false,
        status: refused.error.code === "conflict" ? 409 : 400,
        code: refused.error.code,
        message: refused.error.message,
      } as const);
}

/** Full editor edit: only the trainer's own plan, through the guarded patch service. */
async function replaceAuthored(
  context: Readonly<Coach>,
  owner: string,
  id: string,
  patch: Readonly<CoachPlanEdit>,
) {
  const { db, userId, locale } = context;
  const plan = await findPlan(db, id, owner, locale);

  if (plan === undefined || plan.created_by_user_id !== userId) return missing;
  const now = context.now?.() ?? Date.now();

  const result = await patchPlan(
    db,
    id,
    owner,
    patch,
    { now, today: context.today ?? berlinToday(now), locale },
    { exerciseVisibilityUserId: "" },
  );

  if (result.ok) return success(result.plan, 200);
  const { code, message, details } = result.body.error;

  return { ok: false, status: result.status, code, message, details } as const;
}

async function listAuthored(
  context: Readonly<Coach>,
  owner: string,
  query: Readonly<PlanListQuery>,
) {
  const { db, userId, locale } = context;
  const plans = await listPlans(db, owner, query.from ?? null, query.to ?? null, locale, userId);

  return {
    ok: true,
    status: 200,
    value: { plans: plans.map((plan: PlanView<Plan>) => success(plan, 200).value) },
  } as const;
}

export async function coachPlans(
  context: Readonly<Coach>,
  owner: string,
  command: Readonly<Command>,
) {
  const { db, userId, locale } = context;

  if (userId === owner) return missing;
  const access = await ownerAccess(context.gate, userId, owner, "plans");

  if (access === "unavailable") return unavailable;

  if (access !== "allowed") return missing;

  if (command.kind === "create") return create(context, owner, command.body);

  if (command.kind === "list") return listAuthored(context, owner, command.query);

  if (command.kind === "replace") return replaceAuthored(context, owner, command.id, command.patch);

  if (command.kind === "patch") {
    const refused = await refusedMove(context, owner, command);

    if (refused !== null) return refused;
  }

  const changed = await changeAuthoredPlan(
    db,
    owner,
    userId,
    command.id,
    command.kind === "delete" ? "delete" : command.patch,
  );

  if (!changed) return missing;

  if (command.kind === "delete")
    return { ok: true, status: 200, value: { deleted: true, id: command.id } } as const;
  const plan = await findPlan(db, command.id, owner, locale);

  return plan === undefined ? missing : success(plan, 200);
}
