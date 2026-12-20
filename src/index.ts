import { WorkerEntrypoint } from "cloudflare:workers";
import type { AdminAccount } from "./db/admin-accounts";
import { adminAccounts } from "./db/admin-accounts";
import { runRoutines } from "./scheduled";
import { serve } from "./worker";

export type {
  BikeSession,
  Bodyweight,
  ErrorBody,
  ErrorCode,
  Exercise,
  PersonalBest,
  Profile,
  Progression,
  Session,
  SessionExercise,
  SetEntry,
  SetSnapshot,
  StrengthSession,
  WeekStat,
  WeeksResponse,
} from "./types";

export type { TrendPoint, TrendResponse } from "./trend-types";

export type { AdminAccount } from "./db/admin-accounts";

/**
 * Operator RPC for stammkneipe-billing's /admin, only over a service binding with
 * `entrypoint: "MakarraAdmin"`. No public route; billing checks Role:admin before it calls.
 */
export class MakarraAdmin extends WorkerEntrypoint<Env> {
  public accounts(): Promise<AdminAccount[]> {
    return adminAccounts(this.env.DB);
  }
}

export default {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the ExportedHandler contract fixes the runtime's mutable Request, Env, and ExecutionContext types.
  fetch: (request, env, context) => serve(request, env, context),
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the ExportedHandler contract fixes the runtime's mutable ScheduledController, Env, and ExecutionContext types.
  scheduled: (controller, env) => runRoutines(env.DB, controller.scheduledTime),
} satisfies ExportedHandler<Env>;
