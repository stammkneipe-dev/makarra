import { z } from "zod";

/** D1 rows cross the boundary like any raw JSON, so each is parsed once into a domain type. */
export const stravaConnectionRowSchema = z.object({
  user_id: z.string().min(1),
  athlete_id: z.number().int(),
  scope: z.string(),
  access_token: z.string().min(1),
  refresh_token: z.string().min(1),
  expires_at: z.string().min(1),
  connected_at: z.string().min(1),
  updated_at: z.string().min(1),
});

export type StravaConnectionRow = Readonly<z.infer<typeof stravaConnectionRowSchema>>;

export const stravaTransactionRowSchema = z.object({
  user_id: z.string().min(1),
  client: z.enum(["web", "ios", "android"]),
});

export type StravaTransactionRow = Readonly<z.infer<typeof stravaTransactionRowSchema>>;

export const stravaVisibilitySchema = z.enum(["account_default", "followers_only", "only_me"]);

export type StravaVisibilityChoice = z.infer<typeof stravaVisibilitySchema>;

export const stravaExportStatusSchema = z.enum(["pending", "sent", "unknown", "failed"]);

export type StravaExportStatus = z.infer<typeof stravaExportStatusSchema>;

export const stravaExportRowSchema = z.object({
  id: z.string().min(1),
  user_id: z.string().min(1),
  session_id: z.string().min(1),
  sport_type: z.string().min(1),
  visibility: stravaVisibilitySchema,
  status: stravaExportStatusSchema,
  strava_activity_id: z.string().nullable(),
  created_at: z.string().min(1),
  updated_at: z.string().min(1),
});

export type StravaExportRow = Readonly<z.infer<typeof stravaExportRowSchema>>;

/** The confirmed start: wall clock plus offset, exactly what S1's preview consumes. */
export const stravaStartSchema = z.strictObject({
  local: z.string().min(1),
  utc_offset_s: z.number().int().nullable(),
});

export type StravaStartInput = Readonly<z.infer<typeof stravaStartSchema>>;

/** One session to preview or send; the Worker loads the session itself and re-checks it. */
export const stravaPreviewRequestSchema = z.strictObject({
  session_id: z.string().min(1),
  start: stravaStartSchema.nullable(),
  elapsed_s: z.number().int().nullable(),
  include_sets: z.boolean().optional(),
});

export type StravaPreviewRequest = Readonly<z.infer<typeof stravaPreviewRequestSchema>>;

/** The send body: the same confirmed values and the dialog's visibility choice. */
export const stravaExportCreateSchema = z.strictObject({
  session_id: z.string().min(1),
  start: stravaStartSchema.nullable(),
  elapsed_s: z.number().int().nullable(),
  visibility: stravaVisibilitySchema,
});

export type StravaExportCreate = Readonly<z.infer<typeof stravaExportCreateSchema>>;

/** The Strava token endpoint. The athlete is only present on the first exchange. */
export const stravaTokenResponseSchema = z.object({
  access_token: z.string().min(1),
  refresh_token: z.string().min(1),
  expires_at: z.number().int().positive(),
  athlete: z.object({ id: z.number().int() }).optional(),
  scope: z.string().optional(),
});

export type StravaTokenResponse = Readonly<z.infer<typeof stravaTokenResponseSchema>>;

/** Only the id fields of the created activity; the rest of Strava's JSON is ignored. */
export const stravaActivityResponseSchema = z.object({
  id: z.union([z.number(), z.string()]),
  id_str: z.string().optional(),
});

export type StravaActivityResponse = Readonly<z.infer<typeof stravaActivityResponseSchema>>;

/** Shared hub replies; every field is parsed once at the server boundary. */
export const stravaHubStatusConnectedSchema = z.object({
  status: z.literal("connected"),
  athleteId: z.string().min(1),
  accessExpiresAt: z.iso.datetime({ offset: true }),
});

export const stravaHubStatusDisconnectedSchema = z.object({
  status: z.literal("disconnected"),
});

export const stravaHubStatusResponseSchema = z.union([
  stravaHubStatusConnectedSchema,
  stravaHubStatusDisconnectedSchema,
]);

export const stravaHubStartResponseSchema = z.object({
  authorizationUrl: z.string().min(1),
});

export const stravaHubDisconnectResponseSchema = z.object({
  status: z.literal("disconnected"),
});

export const stravaHubActivityResponseSchema = z.object({
  status: z.literal("sent"),
  activityId: z.string().min(1),
});
