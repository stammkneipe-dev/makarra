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

export default {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the ExportedHandler contract fixes the runtime's mutable Request, Env, and ExecutionContext types.
  fetch: (request, env, context) => serve(request, env, context),
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the ExportedHandler contract fixes the runtime's mutable ScheduledController, Env, and ExecutionContext types.
  scheduled: (controller, env) => runRoutines(env.DB, controller.scheduledTime),
} satisfies ExportedHandler<Env>;
