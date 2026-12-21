import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { userIdOf } from "./auth-flow";
import { createStrength, send } from "./training-flow";
import { CONFIRMED, connectStrava, resetStrava, stravaState } from "./strava-flow";

function exportResponse(token: string, sessionId: string): Promise<Response> {
  return send(
    token,
    "POST",
    "/api/strava/exports",
    JSON.stringify({ session_id: sessionId, ...CONFIRMED, visibility: "only_me" }),
  );
}

/** Makes the stored access token look six hours old without touching the refresh token. */
async function expire(subject: string): Promise<void> {
  await env.DB.prepare(
    "UPDATE strava_connections SET expires_at = '2000-01-01T00:00:00.000Z' WHERE user_id = ?1",
  )
    .bind(await userIdOf(subject))
    .run();
}

beforeEach(async () => {
  await resetStrava();
});

describe("strava token refresh", () => {
  it("refreshes an expired token before sending", async () => {
    const { token } = await connectStrava("strava-refresh");
    const session = await createStrength(token, "2026-12-21");

    await expire("strava-refresh");

    const before = await stravaState();

    expect((await exportResponse(token, session.id)).status).toBe(201);

    const after = await stravaState();

    expect(after.tokenCalls).toBe(before.tokenCalls + 1);
    expect(after.activities).toHaveLength(1);
  });

  it("retries a lost concurrent refresh with the winner's pair", async () => {
    const { token } = await connectStrava("strava-refresh-race");
    const first = await createStrength(token, "2026-12-21");
    const second = await createStrength(token, "2026-12-21");

    await expire("strava-refresh-race");

    const answers = await Promise.all([
      exportResponse(token, first.id),
      exportResponse(token, second.id),
    ]);

    const statuses: number[] = [];

    for (const answer of answers) statuses.push(answer.status);

    expect(statuses).toEqual([201, 201]);
  });
});
