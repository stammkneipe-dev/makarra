import { env } from "cloudflare:workers";
import { expect, it } from "vitest";
import { z } from "zod";
import { createApp } from "../src/app";
import { confirm } from "../src/services/ai-actions";
import { chat, refusal } from "../src/services/ai-coach";
import { profile } from "../src/services/ai-provider";
import { streamChat } from "../src/services/ai-stream";
import { setup } from "./ai-flow";
import {
  answer,
  config,
  bodyweights,
  names,
  events,
  gateway,
  held,
  readUntil,
  recording,
  sse,
  toolCall,
  toolStream,
  streamed,
  withGlobalFetch,
  yes,
} from "./ai-stream-flow";

it("still answers when the tool budget is spent", async () => {
  const { ctx } = await setup("ai-budget");
  const reads = Array.from({ length: 20 }, () => toolCall("get_profile", "{}"));

  const reply = await chat(
    ctx,
    { id: crypto.randomUUID(), message: "Wie läuft es?" },
    "test",
    config,
    gateway(...reads, answer("Läuft gut, weiter so.")),
  );

  expect(reply).toEqual({ kind: "reply", text: "Läuft gut, weiter so.", card: null });
});

it("streams status, deltas and done in order", async () => {
  const { ctx } = await setup("ai-sse-ok");

  const stream = streamChat(
    ctx,
    { id: crypto.randomUUID(), message: "Wie schwer bin ich?" },
    "test",
    config,
    gateway(sse(toolStream("get_bodyweight_trend", "{}")), streamed("Dein ", "Trend ist stabil.")),
  );

  const got = await events(stream);

  expect(names(got)).toEqual(["status", "status", "delta", "delta", "done"]);
  expect(got[0]?.data).toEqual({ step: "thinking" });
  expect(got[1]?.data).toEqual({ step: "reading", tool: "get_bodyweight_trend" });
  expect(got.at(-1)?.data).toEqual({ text: "Dein Trend ist stabil.", card: null });
});

it("sends the first delta before the upstream answer has finished", async () => {
  const { ctx } = await setup("ai-sse-live");
  const { response, feed } = held();
  const [first = "", ...rest] = (await streamed("Erst ", "dann der Rest.").text()).split("\n\n");

  const stream = streamChat(
    ctx,
    { id: crypto.randomUUID(), message: "Wie geht es weiter?" },
    "test",
    config,
    gateway(response),
  );

  await feed.write(first + "\n\n");
  const reader = stream.pipeThrough(new TextDecoderStream()).getReader();
  const early = await readUntil(reader, "event: delta");

  expect(early).toContain('event: delta\ndata: {"text":"Erst"}');
  expect(early).not.toContain("event: done");

  await feed.write(rest.join("\n\n"));
  await feed.close();
  const all = await readUntil(reader, null, early);

  expect(all).toContain('event: done\ndata: {"text":"Erst dann der Rest.","card":null}');
});

it("streams a refusal as delta and done", async () => {
  const { ctx } = await setup("ai-sse-refuse");

  const stream = streamChat(
    ctx,
    { id: crypto.randomUUID(), message: "Mach meine Hausaufgaben" },
    "test",
    config,
    () => Promise.resolve(Response.json({ choices: [{ message: { content: "NO" } }] })),
  );

  const got = await events(stream);

  expect(got).toEqual([
    { event: "status", data: { step: "thinking" } },
    { event: "delta", data: { text: refusal(ctx.locale) } },
    { event: "done", data: { text: refusal(ctx.locale), card: null } },
  ]);
});

it("ends the stream with an error event when the provider fails", async () => {
  const { ctx } = await setup("ai-sse-error");

  const stream = streamChat(ctx, { id: crypto.randomUUID(), message: "Plan" }, "test", config, () =>
    Promise.resolve(new Response(null, { status: 429 })),
  );

  const got = await events(stream);

  expect(names(got)).toEqual(["status", "error"]);
  expect(got[1]?.data).toEqual({
    code: "coach_offline",
    reason: "provider_limit",
    retryAfter: 60,
  });
});

it("logs bodyweight only after the user confirms the tool card", async () => {
  const { ctx } = await setup("ai-bodyweight");
  const args = JSON.stringify({ measured_on: "2026-12-19", weight_kg: 81.5 });

  const stream = streamChat(
    ctx,
    { id: crypto.randomUUID(), message: "Trag 81,5 kg ein" },
    "test",
    config,
    gateway(sse(toolStream("log_bodyweight", args))),
  );

  const got = await events(stream);

  expect(names(got)).toEqual(["status", "status", "delta", "card", "done"]);

  const card = z
    .object({ kind: z.literal("tool"), title: z.string(), token: z.string(), summary: z.string() })
    .parse(got[3]?.data);

  expect(card.title).toBe("Log bodyweight");
  expect(card.summary).toContain("81.5 kg");
  expect(card.summary).not.toMatch(/measured_on|weight_kg/u);
  expect(z.object({ text: z.string() }).parse(got[2]?.data).text).toContain("weigh-in");
  expect(await bodyweights(ctx.userId)).toHaveLength(0);
  expect(await confirm(ctx, card.token, false)).toBe(true);
  expect(await bodyweights(ctx.userId)).toMatchObject([{ weight_kg: 81.5 }]);
});

it("never accepts owner, neither in the schema nor in the arguments", async () => {
  const { ctx } = await setup("ai-owner");
  const other = await setup("ai-owner-other");
  const args = JSON.stringify({ owner: other.ctx.userId });

  const { bodies, transport } = recording(
    yes(),
    toolCall("list_sessions", args),
    answer("Nichts."),
  );

  const input = { id: crypto.randomUUID(), message: "Sessions?" };
  const reply = await chat(ctx, input, "test", config, transport);

  expect(reply).toMatchObject({ kind: "reply", text: "Nichts." });

  const tools = JSON.stringify(
    z.object({ tools: z.array(z.json()) }).parse(JSON.parse(z.string().parse(bodies[1]))),
  );

  expect(tools).not.toContain('"owner"');
  expect(tools).not.toContain("list_athletes");
  expect(tools).toContain("log_bodyweight");
  expect(bodies[2]).toContain("Invalid arguments");
});

it("keeps the JSON path for old clients and sends tool cards as note", async () => {
  const { ctx, token } = await setup("ai-json");
  const app = createApp(ctx.clock);
  const args = JSON.stringify({ measured_on: "2026-12-18", weight_kg: 80 });
  const bindings = { ...env, ...config, COACH_ALLOWLIST: ctx.userId };
  const headers = { Authorization: "Bearer " + token, "Content-Type": "application/json" };

  const call = (path: string, method: string, body: string) =>
    app.fetch(
      new Request("https://example.com/api/coach/" + path, { method, headers, body }),
      bindings,
    );

  await call("consent", "PUT", JSON.stringify({ provider: profile(config).id }));

  const text = "Comparing morning weigh-ins helps you see the trend. Is the date right?";
  await withGlobalFetch([toolCall("log_bodyweight", args), answer(text)], async () => {
    const message = JSON.stringify({ id: crypto.randomUUID(), message: "80 kg" });
    const response = await call("messages", "POST", message);

    expect(response.status).toBe(200);
    expect(response.headers.get("Content-Type")).toContain("application/json");

    const reply = z
      .object({ text: z.string(), card: z.looseObject({ kind: z.string(), summary: z.string() }) })
      .parse(await response.json());

    expect(reply.card.kind).toBe("note");
    expect(reply.text).toBe(text);
    expect(reply.card.summary).toContain("Log bodyweight · 80 kg");
    expect(reply.card).not.toHaveProperty("title");
  });
});
