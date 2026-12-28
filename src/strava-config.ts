import { z } from "zod";

/**
 * Strava is off unless either the direct client values (STRAVA_CLIENT_ID, STRAVA_CLIENT_SECRET,
 * STRAVA_TOKEN_KEY) or the shared hub values (STRAVA_HUB_URL, STRAVA_HUB_SECRET) are complete.
 * Partial hub configuration fails closed instead of falling back to the direct provider.
 */
declare global {
  interface Env {
    STRAVA_CLIENT_ID?: string;
    STRAVA_CLIENT_SECRET?: string;
    STRAVA_TOKEN_KEY?: string;
    STRAVA_REDIRECT_URI?: string;
    STRAVA_HUB_URL?: string;
    STRAVA_HUB_SECRET?: string;
  }

  namespace Cloudflare {
    interface Env {
      STRAVA_CLIENT_ID?: string;
      STRAVA_CLIENT_SECRET?: string;
      STRAVA_TOKEN_KEY?: string;
      STRAVA_REDIRECT_URI?: string;
      STRAVA_HUB_URL?: string;
      STRAVA_HUB_SECRET?: string;
    }
  }
}

/** Only activity:write is ever requested; a stored connection with another scope is refused. */
export const STRAVA_SCOPE = "activity:write";

/** The Ory issuer whose identity subject the hub knows; never a local id, email or client input. */
export const STRAVA_ORY_ISSUER = "https://auth.stammkneipe.dev";

/** The only environment this feature reads; Env provides every field as optional. */
export type StravaEnv = Readonly<{
  STRAVA_CLIENT_ID?: string | undefined;
  STRAVA_CLIENT_SECRET?: string | undefined;
  STRAVA_TOKEN_KEY?: string | undefined;
  STRAVA_REDIRECT_URI?: string | undefined;
  STRAVA_HUB_URL?: string | undefined;
  STRAVA_HUB_SECRET?: string | undefined;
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

/** The parsed shared hub configuration; the base URL has no trailing slash. */
export type StravaHubConfig = Readonly<{
  url: string;
  origin: string;
  secret: string;
}>;

type HubSetting =
  | { readonly kind: "absent" }
  | { readonly kind: "invalid" }
  | { readonly kind: "configured"; readonly config: StravaHubConfig };

function hubSetting(env: StravaEnv): HubSetting {
  const rawUrl = env.STRAVA_HUB_URL ?? "";
  const rawSecret = env.STRAVA_HUB_SECRET ?? "";

  if (rawUrl === "" && rawSecret === "") return { kind: "absent" };

  if (rawUrl === "" || rawSecret === "") return { kind: "invalid" };

  if (rawSecret.length < 32 || /\s/u.test(rawSecret)) return { kind: "invalid" };

  const parsed = z.url({ protocol: /^https?$/u }).safeParse(rawUrl.trim());

  if (!parsed.success) return { kind: "invalid" };

  const url = new URL(parsed.data);

  if (url.username !== "" || url.password !== "" || url.search !== "" || url.hash !== "")
    return { kind: "invalid" };

  const loopback =
    url.hostname === "localhost" || url.hostname === "127.0.0.1" || url.hostname === "[::1]";

  const allowed = url.protocol === "https:" || (url.protocol === "http:" && loopback);

  if (!allowed) return { kind: "invalid" };

  return {
    kind: "configured",
    config: {
      url: url.toString().replace(/\/+$/u, ""),
      origin: url.origin,
      secret: rawSecret,
    },
  };
}

function legacyConfig(env: StravaEnv): StravaConfig | undefined {
  const parsed = configSchema.safeParse({
    clientId: env.STRAVA_CLIENT_ID ?? "",
    clientSecret: env.STRAVA_CLIENT_SECRET ?? "",
    tokenKey: env.STRAVA_TOKEN_KEY ?? "",
    redirectUri: env.STRAVA_REDIRECT_URI,
  });

  return parsed.success ? parsed.data : undefined;
}

/** The direct-provider configuration; absent in hub mode and on partial hub configuration. */
export function stravaConfig(env: StravaEnv): StravaConfig | undefined {
  return hubSetting(env).kind === "absent" ? legacyConfig(env) : undefined;
}

/** The shared hub configuration; absent unless both hub values are valid. */
export function stravaHubConfig(env: StravaEnv): StravaHubConfig | undefined {
  const setting = hubSetting(env);

  return setting.kind === "configured" ? setting.config : undefined;
}

export type StravaIntegration =
  | { readonly kind: "off" }
  | { readonly kind: "legacy"; readonly config: StravaConfig }
  | { readonly kind: "hub"; readonly config: StravaHubConfig };

/** One boundary for mode selection: complete hub wins, partial hub is off, otherwise legacy. */
export function stravaIntegration(env: StravaEnv): StravaIntegration {
  const hub = hubSetting(env);

  if (hub.kind === "configured") return { kind: "hub", config: hub.config };

  if (hub.kind === "invalid") return { kind: "off" };

  const legacy = legacyConfig(env);

  return legacy === undefined ? { kind: "off" } : { kind: "legacy", config: legacy };
}

/** The callback Strava redirects to: the deployment's fixed URI or this origin's route. */
export function stravaRedirectUri(config: Readonly<StravaConfig>, requestUrl: string): string {
  return config.redirectUri ?? new URL("/strava/callback", requestUrl).toString();
}
