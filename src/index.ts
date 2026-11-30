import { createApp } from "./app";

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
} satisfies ExportedHandler<Env>;
