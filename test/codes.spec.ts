import { env } from "cloudflare:workers";
import { beforeAll, describe, expect, it } from "vitest";
import { z } from "zod";

import { ORY_ONLY, sessionOf, stageLogin } from "./ory-flow";
import { appFetch, createBrowserToken } from "./auth-flow";
import { send, userToken } from "./training-flow";
import { structured, toolErrorCode } from "./mcp-flow";

// The billing double (test/billing-double.ts) answers redeem by the code.

const HIDDEN = "code-only-1";

const LinkSchema = z.strictObject({ kind: z.literal("link"), url: z.url(), label: z.string() });

const ProgramSchema = z.strictObject({
  kind: z.literal("program"),
  program_id: z.string(),
  title: z.string(),
  label: z.string(),
});

const ErrorSchema = z.object({
  error: z.object({ code: z.string(), details: z.object({ reason: z.string() }) }),
});

const ProgramListSchema = z.object({ programs: z.array(z.object({ id: z.string() })) });

function redeem(token: string, code: string): Promise<Response> {
  return send(token, "POST", "/api/codes/redeem", JSON.stringify({ code }));
}

async function programIds(token: string): Promise<string[]> {
  const response = await send(token, "GET", "/api/programs");

  return ProgramListSchema.parse(await response.json()).programs.map((program) => program.id);
}

/** Status and `details.reason` of a refused redemption. */
async function refusalOf(token: string, code: string): Promise<[number, string]> {
  const response = await redeem(token, code);
  const { error } = ErrorSchema.parse(await response.json());

  return [response.status, error.details.reason];
}

beforeAll(async () => {
  await env.DB.batch([
    env.DB.prepare(
      "INSERT INTO programs (id, user_id, client_request_id, title, description, experience," +
        " equipment, sessions_per_week, weeks, deload_week, deload_load_percent, next_program_id," +
        " position, created_at, updated_at, listed) VALUES (?1, NULL, NULL, 'Nur mit Code', ''," +
        " 'beginner', 'gym', 3, 8, NULL, 70, NULL, 99, ?2, ?2, 0)",
    ).bind(HIDDEN, "2026-12-05T00:00:00.000Z"),
    env.DB.prepare(
      "INSERT INTO program_translations (program_id, locale, title, description)" +
        " VALUES (?1, 'es', 'Solo con código', '')",
    ).bind(HIDDEN),
  ]);
});

describe("POST /api/codes/redeem", () => {
  it("returns a link code's url and label", async () => {
    const response = await redeem(await userToken("code-link"), " makarra-review ");

    expect(response.status).toBe(200);
    expect(response.headers.get("cache-control")).toBe("private, no-store");
    expect(LinkSchema.parse(await response.json())).toEqual({
      kind: "link",
      url: "https://makarra.stammkneipe.dev",
      label: "Makarra",
    });
  });

  it("asks billing for makarra:<user_id> without an Ory identity", async () => {
    const response = await redeem(await userToken("code-unlinked"), "WHOAMI");
    const { label } = LinkSchema.parse(await response.json());

    expect(label).toMatch(/^makarra:.+/u);
  });

  it("grants an unlisted program once, idempotently, and lists it", async () => {
    const token = await userToken("code-program");
    const other = await userToken("code-program-other");

    expect(await programIds(token)).not.toContain(HIDDEN);

    const first = await redeem(token, "program-" + HIDDEN);
    const again = await redeem(token, "PROGRAM-" + HIDDEN);
    const expected = { kind: "program", program_id: HIDDEN, title: "Nur mit Code", label: "Gift" };

    expect(first.status).toBe(200);
    expect(again.status).toBe(200);
    expect(ProgramSchema.parse(await first.json())).toEqual(expected);
    expect(ProgramSchema.parse(await again.json())).toEqual(expected);

    expect(await programIds(token)).toContain(HIDDEN);
    expect(await programIds(other)).not.toContain(HIDDEN);

    const detail = await send(token, "GET", "/api/programs/" + HIDDEN);

    expect(detail.status).toBe(200);
  });
});

describe("POST /api/codes/redeem localization", () => {
  it("lets ?locale= win over Accept-Language on the granted program title", async () => {
    const token = await userToken("code-program-locale");

    const response = await appFetch("/api/codes/redeem?locale=es", {
      method: "POST",
      headers: {
        Authorization: "Bearer " + token,
        "Accept-Language": "de-DE,de",
        "content-type": "application/json",
      },
      body: JSON.stringify({ code: "program-" + HIDDEN }),
    });

    expect(response.status).toBe(200);
    expect(response.headers.get("Vary")).toContain("Accept-Language");
    expect(ProgramSchema.parse(await response.json())).toEqual({
      kind: "program",
      program_id: HIDDEN,
      title: "Solo con código",
      label: "Gift",
    });
  });
});

describe("POST /api/codes/redeem subjects and refusals", () => {
  it("asks billing for the Kratos id when the user has one", async () => {
    const oryId = crypto.randomUUID();
    const callback = await stageLogin(ORY_ONLY, "ory", { subject: oryId, email: "c@ory.test" });
    const token = await createBrowserToken(sessionOf(callback), "Coach code");
    const { label } = LinkSchema.parse(await (await redeem(token, "WHOAMI")).json());

    expect(label).toBe(oryId);
  });

  it("answers code_unknown for a program this Worker does not ship", async () => {
    const token = await userToken("code-missing");

    expect(await refusalOf(token, "PROGRAM-NOPE")).toEqual([404, "code_unknown"]);
  });

  it.each([
    ["NOPE", 404, "code_unknown"],
    ["EXPIRED", 404, "code_unknown"],
    ["USED-UP", 409, "code_used_up"],
    ["SLOW", 429, "rate_limited"],
    ["DOWN", 503, "billing_unavailable"],
    ["BROKEN", 503, "billing_unavailable"],
  ])("maps %s to %i %s", async (code, status, reason) => {
    const token = await userToken("code-refused");

    expect(await refusalOf(token, code)).toEqual([status, reason]);
  });

  it("rejects a missing code and an anonymous caller", async () => {
    expect((await redeem(await userToken("code-empty"), "")).status).toBe(400);
    expect((await send("ft_nope", "POST", "/api/codes/redeem", "{}")).status).toBe(401);
  });
});

describe("unlisted program without a grant", () => {
  const start = JSON.stringify({ program_id: HIDDEN });

  it("hides it from GET /api/programs/:id, POST /api/program-runs and start_program", async () => {
    const token = await userToken("code-ungranted");

    expect((await send(token, "GET", "/api/programs/" + HIDDEN)).status).toBe(404);
    expect((await send(token, "POST", "/api/program-runs", start)).status).toBe(404);
    expect(await toolErrorCode(token, "start_program", start)).toBe("not_found");
  });

  it("opens all three after redeeming the code", async () => {
    const api = await userToken("code-granted-api");
    const mcp = await userToken("code-granted-mcp");

    expect((await redeem(api, "program-" + HIDDEN)).status).toBe(200);
    expect((await redeem(mcp, "program-" + HIDDEN)).status).toBe(200);

    expect((await send(api, "GET", "/api/programs/" + HIDDEN)).status).toBe(200);
    expect((await send(api, "POST", "/api/program-runs", start)).status).toBe(201);
    expect(await structured(mcp, "start_program", start)).toMatchObject({ program_id: HIDDEN });
  });
});
