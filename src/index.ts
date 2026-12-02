import { createApp } from "./app";
import { runRoutines } from "./scheduled";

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
  TrendPoint,
  TrendResponse,
  WeekStat,
  WeeksResponse,
} from "./types";

export default {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the ExportedHandler contract fixes the runtime's mutable Request, Env, and ExecutionContext types.
  fetch: (request, env, context) => createApp().fetch(request, env, context),
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the ExportedHandler contract fixes the runtime's mutable ScheduledController, Env, and ExecutionContext types.
  scheduled: (controller, env) => runRoutines(env.DB, controller.scheduledTime),
} satisfies ExportedHandler<Env>;
