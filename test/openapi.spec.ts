import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

import { createApp } from "../src/app";
import { openApiDocument } from "../src/openapi";
import { appFetch } from "./auth-flow";
import { send, userToken } from "./training-flow";

const HTTP_METHODS = new Set(["GET", "POST", "PUT", "PATCH", "DELETE"]);

function honoOperations(): string[] {
  const seen = new Set<string>();

  for (const route of createApp().routes) {
    const method = route.method.toUpperCase();

    if (route.path === "*" || !HTTP_METHODS.has(method)) continue;

    const normalized = route.path.replaceAll(/:([a-zA-Z0-9_]+)/gu, "{$1}");

    seen.add(method + " " + normalized);
  }

  return [...seen].toSorted();
}

function openApiOperations(): string[] {
  const seen = new Set<string>();

  for (const [path, item] of Object.entries(openApiDocument.paths)) {
    for (const key of Object.keys(item)) {
      const method = key.toUpperCase();

      if (HTTP_METHODS.has(method)) seen.add(method + " " + path);
    }
  }

  return [...seen].toSorted();
}

describe("openapi document", () => {
  it("matches the committed openapi.json", () => {
    const committed: unknown = JSON.parse(env.TEST_OPENAPI_JSON);

    expect(committed).toEqual(openApiDocument);
  });

  it("matches every route registered on the Hono app", () => {
    expect(
      openApiOperations(),
      "OpenAPI paths drifted from Hono routes — update src/openapi-parts/ and run `pnpm openapi`",
    ).toEqual(honoOperations());
  });

  it("is served behind the bearer token", async () => {
    expect((await appFetch("/openapi.json")).status).toBe(401);

    const token = await userToken("openapi-reader");
    const response = await send(token, "GET", "/openapi.json");

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual(openApiDocument);
  });
});
