import { describe, expect, it } from "vitest";
import { z } from "zod";
import { MAX_BODY_BYTES } from "../src/app-boundary";
import { appFetch } from "./auth-flow";
import { CUSTOM_EXERCISE, send, userToken } from "./training-flow";

const TooLargeSchema = z.object({
  error: z.object({ code: z.literal("validation"), message: z.string() }),
});

function oversized(): string {
  return JSON.stringify({ name: "x", notes: "a".repeat(MAX_BODY_BYTES) });
}

describe("request body limit", () => {
  it("answers 413 with the error body before the route parses JSON", async () => {
    const token = await userToken("body-limit");
    const response = await send(token, "POST", "/api/exercises", oversized());

    expect(response.status).toBe(413);
    expect(TooLargeSchema.safeParse(await response.json()).success).toBe(true);
  });

  it("refuses an oversized streamed body without Content-Length", async () => {
    const token = await userToken("body-limit-stream");
    const bytes = new TextEncoder().encode(oversized());

    const body = new ReadableStream<Uint8Array>({
      // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Streams API hands start a mutable controller.
      start(controller) {
        controller.enqueue(bytes);
        controller.close();
      },
    });

    const headers = { Authorization: "Bearer " + token, "content-type": "application/json" };

    const response = await appFetch("/api/exercises", { method: "POST", headers, body });

    expect(response.status).toBe(413);
  });

  it("keeps a normal create path working", async () => {
    const token = await userToken("body-limit-normal");

    expect((await send(token, "POST", "/api/exercises", CUSTOM_EXERCISE)).status).toBe(201);
  });
});
