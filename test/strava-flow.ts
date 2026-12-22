import { expect } from "vitest";
import { z } from "zod";
import { appFetch, cookieOf, createBrowserToken, loginSessionCookie } from "./auth-flow";
import { seedGlobalExercise } from "./training-flow";

/** The Strava double's state, read back through the outbound router like any other request. */
export const StravaStateSchema = z.object({
  mode: z.string(),
  tokenCalls: z.number(),
  activityCalls: z.number(),
  activities: z.array(z.string()),
  revoked: z.array(z.string()),
  tokens: z.array(z.object({ access: z.string(), athleteId: z.number() })),
  codes: z.number(),
});

export type StravaState = z.infer<typeof StravaStateSchema>;

export const STRAVA_HOST = "https://www.strava.com";

export async function resetStrava(): Promise<void> {
  const response = await fetch(STRAVA_HOST + "/__reset", { method: "POST" });
  expect(response.status).toBe(200);
}

export async function setStravaMode(mode: string): Promise<void> {
  const response = await fetch(STRAVA_HOST + "/__mode?mode=" + encodeURIComponent(mode), {
    method: "POST",
  });

  expect(response.status).toBe(200);
}

export async function stravaState(): Promise<StravaState> {
  const response = await fetch(STRAVA_HOST + "/__state");
  expect(response.status).toBe(200);

  return StravaStateSchema.parse(await response.json());
}

export type Connected = Readonly<{ session: string; token: string }>;

export type RecordingFetch = Readonly<{ calls: readonly Request[]; fetch: typeof fetch }>;

/** A fetch double that records each request and answers with the given response. */
export function recordingFetch(answer: () => Response): RecordingFetch {
  const calls: Request[] = [];

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- mirrors the Workers fetch signature, whose input is mutable.
  const fetchImpl: typeof fetch = (input, init) => {
    const request = new Request(input, init);

    calls.push(request);

    return Promise.resolve(answer());
  };

  return { calls, fetch: fetchImpl };
}

/**
 * Drives the real browser flow: connect, the Strava authorize redirect, the callback with the
 * state cookie, then a bearer token for the API.
 */
export async function connectStrava(subject: string): Promise<Connected> {
  const session = await loginSessionCookie({ subject, email: subject + "@example.com" });
  const start = await appFetch("/strava/connect", { headers: { Cookie: session } });

  expect(start.status).toBe(302);

  const authorize = start.headers.get("location") ?? "";

  expect(authorize).toContain(STRAVA_HOST + "/oauth/authorize");

  const stateCookie = cookieOf(start.headers.getSetCookie(), "ft_strava");
  const provider = await fetch(authorize, { redirect: "manual" });

  expect(provider.status).toBe(302);

  const callbackUrl = provider.headers.get("location") ?? "";

  const callback = await appFetch(callbackUrl, {
    headers: { Cookie: session + "; " + stateCookie },
  });

  expect(callback.headers.get("location")).toBe("/dashboard?strava=connected#konto");

  await seedGlobalExercise();

  const token = await createBrowserToken(session, "Strava " + subject);

  return { session, token };
}

/** The confirmed values one strength session needs; a test overrides single fields. */
export const CONFIRMED = {
  start: { local: "2026-12-21T18:30", utc_offset_s: 3600 },
  elapsed_s: 2520,
} as const;
