import type { z } from "zod";
import { sha256Hex } from "../auth";
import { changeAuthoredPlan } from "../db/coach-plans";
import { findPlan, findPlanByRequest, insertPlan, listPlans } from "../db/plans";
import type { Locale } from "../domain/locale";
import type { IdentityGate } from "../identity-gate";
import type { coachPatchSchema, planCreateSchema, planListQuerySchema } from "../plan-schemas";
import { ownerAccess } from "../shares";
import { preparePlan } from "./plans";
import type { Plan } from "../types";

interface Coach {
  readonly userId: string;
  readonly gate: IdentityGate;
  readonly db: Readonly<D1Database>;
  readonly locale: Locale;
}

type Command =
  | { readonly kind: "list"; readonly query: Readonly<z.infer<typeof planListQuerySchema>> }
  | { readonly kind: "create"; readonly body: z.infer<typeof planCreateSchema> }
  | {
      readonly kind: "patch";
      readonly id: string;
      readonly patch: Readonly<z.infer<typeof coachPatchSchema>>;
    }
  | { readonly kind: "delete"; readonly id: string };

const missing = { ok: false, status: 404, code: "not_found", message: "No such plan." } as const;

async function create(context: Coach, owner: string, body: z.infer<typeof planCreateSchema>) {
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
  const prepared = await preparePlan(db, body, "");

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

export async function coachPlans(context: Coach, owner: string, command: Command) {
  const { db, userId, locale } = context;

  if (userId === owner) return missing;
  const access = await ownerAccess(context.gate, userId, owner, "plans");

  if (access === "unavailable") return unavailable;

  if (access !== "allowed") return missing;

  if (command.kind === "create") return create(context, owner, command.body);

  if (command.kind === "list") {
    const plans = await listPlans(
      db,
      owner,
      command.query.from ?? null,
      command.query.to ?? null,
      locale,
      userId,
    );

    return {
      ok: true,
      status: 200,
      value: { plans: plans.map((plan: PlanView<Plan>) => success(plan, 200).value) },
    } as const;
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
