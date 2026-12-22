import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { send } from "./training-flow";
import { createStrength } from "./training-flow";
import { connectStrava, resetStrava } from "./strava-flow";

/** Files that build the AI coach or the MCP surface: no Strava data may reach them. */
const AI_OR_MCP = /^src\/(mcp\/|services\/ai-|db\/ai-|routes\/ai-)/u;

type SourceFile = Readonly<{ file: string; source: string }>;

/** Every AI or MCP file that mentions Strava at all; the answer must stay empty. */
function stravaInAiFiles(sources: readonly SourceFile[]): string[] {
  const leaking: string[] = [];

  for (const entry of sources)
    if (AI_OR_MCP.test(entry.file) && /strava/iu.test(entry.source)) leaking.push(entry.file);

  return leaking;
}

beforeEach(async () => {
  await resetStrava();
});

describe("strava data boundary", () => {
  it("keeps every Strava reference out of MCP and the AI coach", () => {
    expect(stravaInAiFiles(env.TEST_SERVER_SOURCES)).toEqual([]);
  });

  it("does not add Strava rows to the account export", async () => {
    const { token } = await connectStrava("policy-user");
    const session = await createStrength(token, "2026-12-21");

    await send(
      token,
      "POST",
      "/api/strava/exports",
      JSON.stringify({
        session_id: session.id,
        start: { local: "2026-12-21T18:30", utc_offset_s: 3600 },
        elapsed_s: 2520,
        visibility: "only_me",
      }),
    );

    const exported = await send(token, "GET", "/api/export");

    expect(exported.status).toBe(200);
    expect((await exported.text()).toLowerCase()).not.toContain("strava");
  });
});
