import { z } from "zod";

/**
 * The Strava integration is off unless the client id, the client secret and the token key are all
 * set. They are not part of wrangler.jsonc: the deployment that wants it adds them as vars and
 * secrets, every other deployment keeps the routes hidden. Tokens are always encrypted with the
 * dedicated token key; there is no fallback and no plaintext path.
 */
declare global {
  interface Env {
    STRAVA_CLIENT_ID?: string;
    STRAVA_CLIENT_SECRET?: string;
    STRAVA_TOKEN_KEY?: string;
    STRAVA_REDIRECT_URI?: string;
  }

  namespace Cloudflare {
    interface Env {
      STRAVA_CLIENT_ID?: string;
      STRAVA_CLIENT_SECRET?: string;
      STRAVA_TOKEN_KEY?: string;
      STRAVA_REDIRECT_URI?: string;
    }
  }
}

/** Only activity:write is ever requested; a stored connection with another scope is refused. */
export const STRAVA_SCOPE = "activity:write";

/** The only environment this feature reads; Env provides every field as optional. */
export type StravaEnv = Readonly<{
  STRAVA_CLIENT_ID?: string | undefined;
  STRAVA_CLIENT_SECRET?: string | undefined;
  STRAVA_TOKEN_KEY?: string | undefined;
  STRAVA_REDIRECT_URI?: string | undefined;
}>;

const optionalText = z
  .string()
  .optional()
  .transform((value) => (value === undefined || value === "" ? null : value));

const configSchema = z.object({
  clientId: z.string().trim().min(1),
  clientSecret: z.string().min(1),
  // Required: a missing key turns the feature off instead of storing weakly encrypted tokens.
  tokenKey: z.string().min(1),
  redirectUri: optionalText,
});

/** The parsed configuration; absent while the feature flag is off or a value is empty. */
export type StravaConfig = Readonly<z.infer<typeof configSchema>>;

/** Reads the flag at the boundary: both client values present means on, anything else means off. */
export function stravaConfig(env: StravaEnv): StravaConfig | undefined {
  const parsed = configSchema.safeParse({
    clientId: env.STRAVA_CLIENT_ID ?? "",
    clientSecret: env.STRAVA_CLIENT_SECRET ?? "",
    tokenKey: env.STRAVA_TOKEN_KEY ?? "",
    redirectUri: env.STRAVA_REDIRECT_URI,
  });

  return parsed.success ? parsed.data : undefined;
}

/** The callback Strava redirects to: the deployment's fixed URI or this origin's route. */
export function stravaRedirectUri(config: Readonly<StravaConfig>, requestUrl: string): string {
  return config.redirectUri ?? new URL("/strava/callback", requestUrl).toString();
}
