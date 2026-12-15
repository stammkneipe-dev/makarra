import { describe, expect, it } from "vitest";
import { z } from "zod";

import { MAX_BODY_BYTES } from "../src/app-boundary";
import { appFetch } from "./auth-flow";
import { initialize, mcpPost, PROTOCOL_VERSION } from "./mcp-flow";
import { REDIRECT_URI } from "./oauth-flow";
import { userToken } from "./training-flow";

const OAuthErrorSchema = z.object({ error: z.string() });

/** Larger than the limit once JSON quoting and the field name are counted. */
function oversizedJson(): string {
  return JSON.stringify({ padding: "a".repeat(MAX_BODY_BYTES) });
}

/** A body without Content-Length, so only counting the stream can refuse it. */
function streamedBody(text: string): ReadableStream<Uint8Array> {
  const bytes = new TextEncoder().encode(text);

  return new ReadableStream<Uint8Array>({
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Streams API hands start a mutable controller.
    start(controller) {
      controller.enqueue(bytes);
      controller.close();
    },
  });
}

function registration(ip: string, body: string): Promise<Response> {
  return appFetch("/oauth/register", {
    method: "POST",
    headers: { "content-type": "application/json", "CF-Connecting-IP": ip },
    body,
  });
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the fetch init takes the mutable stream type; the test only hands it through.
function tokenRequest(body: string | ReadableStream<Uint8Array>): Promise<Response> {
  return appFetch("/oauth/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body,
  });
}

describe("worker body limit: /mcp", () => {
  it("refuses an oversized body with 413", async () => {
    const token = await userToken("worker-limit-mcp");

    expect((await mcpPost(token, oversizedJson())).status).toBe(413);
  });

  it("refuses an oversized streamed body without Content-Length", async () => {
    const token = await userToken("worker-limit-mcp-stream");

    const response = await appFetch("/mcp", {
      method: "POST",
      headers: {
        authorization: "Bearer " + token,
        "content-type": "application/json",
        accept: "application/json, text/event-stream",
        "mcp-protocol-version": PROTOCOL_VERSION,
      },
      body: streamedBody(oversizedJson()),
    });

    expect(response.status).toBe(413);
  });

  it("still serves a normal call", async () => {
    const token = await userToken("worker-limit-mcp-ok");

    expect((await initialize(token)).serverInfo.name).toBe("makarra");
  });
});

describe("worker body limit: OAuth", () => {
  it("refuses an oversized /oauth/token body with an OAuth error", async () => {
    const response = await tokenRequest(
      streamedBody("grant_type=authorization_code&code=" + "x".repeat(MAX_BODY_BYTES)),
    );

    expect(response.status).toBe(413);
    expect(OAuthErrorSchema.parse(await response.json()).error).toBe("invalid_request");
  });

  it("still answers a normal /oauth/token request", async () => {
    const response = await tokenRequest("grant_type=authorization_code&code=not-a-code");

    expect(response.status).toBe(401);
    expect(OAuthErrorSchema.safeParse(await response.json()).success).toBe(true);
  });

  it("refuses an oversized /oauth/register body with an OAuth error", async () => {
    const response = await registration("198.51.100.80", oversizedJson());

    expect(response.status).toBe(413);
    expect(OAuthErrorSchema.parse(await response.json()).error).toBe("invalid_request");
  });

  it("still registers a normal /oauth/register request", async () => {
    const response = await registration(
      "198.51.100.81",
      JSON.stringify({
        client_name: "Body limit",
        redirect_uris: [REDIRECT_URI],
        token_endpoint_auth_method: "none",
      }),
    );

    expect(response.status).toBe(201);
  });
});
