import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

import { openApiDocument } from "../src/openapi";
import { appFetch } from "./auth-flow";
import { send, userToken } from "./training-flow";

describe("openapi document", () => {
  it("matches the committed openapi.json", () => {
    const committed: unknown = JSON.parse(env.TEST_OPENAPI_JSON);

    expect(committed).toEqual(openApiDocument);
  });

  it("is served behind the bearer token", async () => {
    expect((await appFetch("/openapi.json")).status).toBe(401);

    const token = await userToken("openapi-reader");
    const response = await send(token, "GET", "/openapi.json");

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual(openApiDocument);
  });
});
