import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { z } from "zod";
import { userIdOf } from "./auth-flow";
import { createStrength, send } from "./training-flow";
import { CONFIRMED, connectStrava, resetStrava, stravaState } from "./strava-flow";

const CountSchema = z.object({ n: z.number() });

async function countOf(table: string, userId: string): Promise<z.infer<typeof CountSchema> | null> {
  const row = await env.DB.prepare("SELECT count(*) AS n FROM " + table + " WHERE user_id = ?1")
    .bind(userId)
    .first();

  return CountSchema.nullable().parse(row);
}

beforeEach(async () => {
  await resetStrava();
});

describe("strava account deletion", () => {
  it("deletes connection and export rows with the account", async () => {
    const { token } = await connectStrava("strava-export-delete");
    const userId = await userIdOf("strava-export-delete");
    const session = await createStrength(token, "2026-12-21");

    await send(
      token,
      "POST",
      "/api/strava/exports",
      JSON.stringify({
        session_id: session.id,
        ...CONFIRMED,
        visibility: "only_me",
      }),
    );

    const deleted = await send(
      token,
      "DELETE",
      "/api/account",
      JSON.stringify({ email: "strava-export-delete@example.com" }),
    );

    expect(deleted.status).toBe(200);
    expect(await countOf("strava_connections", userId)).toEqual({ n: 0 });
    expect(await countOf("strava_exports", userId)).toEqual({ n: 0 });
    expect((await stravaState()).revoked).toHaveLength(1);
  });
});
