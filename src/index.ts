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
  fetch(): Response {
    return Response.json(
      { error: { code: "not_implemented", message: "Not implemented." } },
      { status: 501 },
    );
  },
} satisfies ExportedHandler<Env>;
