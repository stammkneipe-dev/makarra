import { env } from "cloudflare:workers";
import { expect, it } from "vitest";
import { createApp } from "../src/app";
import { client, profile, provider } from "../src/services/ai-provider";
import type { Provider } from "../src/services/ai-provider";
import { readRequest } from "../src/mcp/ai-reads";
import { messageSchema } from "../src/services/ai-coach";
import { userToken } from "./training-flow";
import { userIdOf } from "./auth-flow";
import { setup } from "./ai-flow";
import { card } from "../src/services/ai-actions";

const config: Provider = {
  COACH_ALLOWLIST: "",
  COACH_ENABLED: "true",
  COACH_API_KEY: "fixture",
  COACH_BASE_URL: "https://ai-gateway.vercel.sh/v1",
  COACH_MODEL: "test",
};

it("admits every account with * and only listed accounts otherwise", () => {
  const open = { ...env, ...config, COACH_ALLOWLIST: "*" };
  const listed = { ...env, ...config, COACH_ALLOWLIST: "alice, bob" };

  expect(provider(open, "new-account")).not.toBeNull();
  expect(provider(listed, "bob")).not.toBeNull();
  expect(provider(listed, "carol")).toBeNull();
  expect(provider({ ...listed, COACH_ALLOWLIST: " , " }, "")).toBeNull();
});

it("constructs a Workers request without forwarding credentials on redirects", async () => {
  const requests: Request[] = [];

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Mirror the Workers fetch signature to exercise its native Request constructor.
  const complete = client(config, (url, init) => {
    requests.push(new Request(url, init));

    return Promise.resolve(Response.json({ choices: [{ message: { content: "YES" } }] }));
  });

  const result = await complete("gate", "training", 16);

  expect(requests[0]?.redirect).toBe("manual");
  expect(result).toEqual({ kind: "text", text: "YES" });
});

it.each([402, 403, 429])("maps %i and embedded limits without fallback", async (status) => {
  let calls = 0;

  const complete = client(config, () => {
    calls += 1;

    return Promise.resolve(new Response(null, { status }));
  });

  const expected = { kind: "offline", reason: "provider_limit" };
  expect(await complete("scope", "message", 16)).toEqual(expected);
  expect(calls).toBe(1);

  const embedded = client(config, () =>
    Promise.resolve(Response.json({ error: { code: status } })),
  );

  expect(await embedded("scope", "message", 16)).toEqual(expected);
});

it("rejects owner, athletes, untrusted history and oversized messages", () => {
  expect(readRequest.safeParse({ read: "list_sessions", owner: "foreign" }).success).toBe(false);
  expect(readRequest.safeParse({ read: "list_athletes" }).success).toBe(false);
  const input = { message: "Hello", id: crypto.randomUUID() };
  expect(messageSchema.safeParse({ ...input, history: [] }).success).toBe(false);
  expect(messageSchema.safeParse({ ...input, message: "x".repeat(1001) }).success).toBe(false);
});

it("accepts the kickoff shape, rejects unknown values and keeps the old shape working", () => {
  const id = crypto.randomUUID();
  expect(messageSchema.safeParse({ id, message: "Plan" }).success).toBe(true);
  expect(messageSchema.safeParse({ id, message: "", kickoff: "onboarding" }).success).toBe(true);
  expect(messageSchema.safeParse({ id, message: "" }).success).toBe(false);
  expect(messageSchema.safeParse({ id, message: "Plan", kickoff: "bogus" }).success).toBe(false);
  expect(messageSchema.safeParse({ id, message: "Plan", kickoff: "onboarding" }).success).toBe(
    true,
  );
});

it("decodes compatible completions and hides transport and malformed provider errors", async () => {
  const good = client(config, () =>
    Promise.resolve(Response.json({ choices: [{ message: { content: "YES" } }] })),
  );

  expect(await good("gate", "training", 16)).toEqual({ kind: "text", text: "YES" });
  const network = client(config, () => Promise.reject(new Error("fixture")));
  const broken = client(config, () => Promise.resolve(new Response("not JSON")));
  const expected = { kind: "offline", reason: "provider_error" };
  expect(await network("gate", "training", 16)).toEqual(expected);
  expect(await broken("gate", "training", 16)).toEqual(expected);
});

it("dismisses a card via HTTP and rejects the same token on confirm", async () => {
  const { ctx, token } = await setup("ai-dismiss");
  const bindings = { ...env, ...config, COACH_ALLOWLIST: ctx.userId };
  const app = createApp(ctx.clock);

  const call = (path: string, method: string, body: string) =>
    app.fetch(
      new Request("https://example.com/api/coach/" + path, {
        method,
        headers: { Authorization: "Bearer " + token, "Content-Type": "application/json" },
        body,
      }),
      bindings,
    );

  expect(
    (await call("consent", "PUT", JSON.stringify({ provider: profile(config).id }))).status,
  ).toBe(200);

  const pending = await card(ctx, {
    kind: "start",
    id: "ganzkoerper-einsteiger-2",
    weekdays: [1, 3],
  });

  const body = JSON.stringify({ token: pending?.token });
  expect((await call("dismiss", "POST", body)).status).toBe(200);
  expect((await call("confirm", "POST", body)).status).toBe(409);
});

it("requires auth and fresh consent after a provider change", async () => {
  const app = createApp(Date.now);
  const token = await userToken("ai-auth");
  const bindings = { ...env, ...config, COACH_ALLOWLIST: await userIdOf("ai-auth") };
  const url = "https://example.com/api/coach/";
  const headers = { Authorization: "Bearer " + token, "Content-Type": "application/json" };
  expect((await app.fetch(new Request(url + "status"), bindings)).status).toBe(401);

  const put = new Request(url + "consent", {
    method: "PUT",
    headers,
    body: JSON.stringify({ provider: profile(config).id }),
  });

  expect((await app.fetch(put, bindings)).status).toBe(200);
  const status = await app.fetch(new Request(url + "status", { headers }), bindings);
  expect(await status.json()).toMatchObject({ available: true, consent: true });
  bindings.COACH_BASE_URL = "https://example.invalid/v1";

  const blocked = await app.fetch(
    new Request(url + "messages", { method: "POST", headers, body: "{}" }),
    bindings,
  );

  expect(blocked.status).toBe(409);
});
