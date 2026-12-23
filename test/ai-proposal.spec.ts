import { expect, it } from "vitest";
import { z } from "zod";
import { history, remaining } from "../src/db/ai-coach";
import { listPlans } from "../src/db/plans";
import { card, confirm, draft } from "../src/services/ai-actions";
import { chat } from "../src/services/ai-coach";
import { streamChat } from "../src/services/ai-stream";
import { db, now, setup } from "./ai-flow";
import {
  answer,
  config,
  events,
  gateway,
  names,
  recording,
  sse,
  streamed,
  toolCall,
  toolStream,
  yes,
} from "./ai-stream-flow";

const preview = z.object({ token: z.uuid(), summary: z.string() });
const request = z.object({ messages: z.array(z.object({ content: z.string() })) });

function context(body: string | undefined) {
  const input = request.parse(JSON.parse(z.string().parse(body))).messages.at(-1);

  return z
    .object({ pending: z.json(), history: z.array(z.json()) })
    .parse(JSON.parse(z.string().parse(input?.content)));
}

const exercise = { id: "barbell-squat", sets: 3, reps: 8, kg: 42.5, rest: 90 };
const day = { date: "2026-12-21", title: "Beine", exercises: [exercise] };
const schedule = JSON.stringify({ days: [day] });

async function proposeMonday() {
  const { ctx } = await setup(crypto.randomUUID());
  const german: typeof ctx = { ...ctx, locale: "de" };
  const input = { id: crypto.randomUUID(), message: "Montag ist wenig Zeit für Beine." };
  const why = "Mit drei Sätzen Kniebeugen nutzt du die kurze Zeit am Montag für die Beine.";
  const invite = " Soll ich die Pausen anpassen?";
  const text = why + invite;

  const { bodies, transport } = recording(
    yes(),
    sse(toolStream("create_schedule", schedule, "Schon gespeichert!")),
    streamed("  " + why, " Soll ich", " die Pausen anpassen?  "),
  );

  const got = await events(streamChat(german, input, "test", config, transport));

  return { german, input, why, invite, text, bodies, got };
}

it("streams only the verified explanation before the card and records the same text", async () => {
  const { german, input, why, invite, text, bodies, got } = await proposeMonday();

  expect(names(got)).toEqual(["status", "status", "delta", "delta", "card", "done"]);
  expect(got.slice(2, 4)).toEqual([
    { event: "delta", data: { text: why } },
    { event: "delta", data: { text: invite } },
  ]);
  const proposal = preview.parse(got[4]?.data);

  expect(proposal.summary).toContain("3 × 8 · 42,5 kg · 90 s Pause");
  expect(got[5]?.data).toEqual({ text, card: got[4]?.data });
  expect(await history(db, german.userId, now)).toEqual([{ message: input.message, reply: text }]);
  expect(await remaining(db, german.userId, now)).toBe(49);
  expect(bodies).toHaveLength(3);
  expect(JSON.parse(z.string().parse(bodies[1]))).toMatchObject({
    reasoning: { effort: "low" },
  });
  expect(JSON.parse(z.string().parse(bodies[2]))).toMatchObject({
    reasoning: { enabled: false },
    max_tokens: 180,
  });
  expect(bodies[2]).toContain(input.message);
  expect(bodies[2]).toContain("3 × 8 · 42,5 kg");
  expect(bodies[2]).not.toMatch(/"tools"|Schon gespeichert|barbell-squat/u);
  expect(bodies.join("")).not.toContain(proposal.token);
});

it("revises the pending workout before confirmation and writes only the selected version", async () => {
  const { german, input, text, got } = await proposeMonday();
  const proposal = preview.parse(got[4]?.data);
  const revised = { ...day, exercises: [{ ...exercise, rest: 60 }] };

  const followup = recording(
    yes(),
    toolCall("create_schedule", JSON.stringify({ days: [revised] })),
    answer("Mit einer Minute Pause bleibt mehr Zeit für die Kniebeugen. Passt dir das?"),
  );

  const result = await chat(
    german,
    { id: crypto.randomUUID(), message: "Lieber eine Minute Pause" },
    "test",
    config,
    followup.transport,
  );

  expect(context(followup.bodies[1])).toMatchObject({
    history: [{ message: input.message, reply: text }],
    pending: { action: { kind: "schedule", days: [day] }, summary: proposal.summary },
  });
  expect(followup.bodies.join("")).not.toContain(proposal.token);
  const revision = z.object({ card: preview }).parse(result).card;

  expect(revision.summary).toContain("60 s Pause");
  const plans = () => listPlans(db, german.userId, null, null, german.locale);
  expect(await plans()).toHaveLength(0);
  expect(await confirm(german, revision.token, false)).toBe(true);
  expect(await plans()).toMatchObject([
    { exercises: [{ sets: [{ rest_seconds: 60 }, { rest_seconds: 60 }, { rest_seconds: 60 }] }] },
  ]);
  expect(await draft(german)).toBeNull();
});

it("answers a question during onboarding from the pending program, never from an assumed run", async () => {
  const { ctx } = await setup("coach-plan-question");
  const onboarding = { frequency: 2, equipment: "home", target: 2 };
  const input = { id: crypto.randomUUID(), message: "Help me get started", onboarding };
  const start = { id: "zuhause-ganzkoerper-2", weekdays: [1, 4] };
  const text = "Two home sessions leave room for recovery. Would other days fit better?";

  const result = await chat(
    ctx,
    input,
    "test",
    config,
    gateway(toolCall("start_program", JSON.stringify(start)), answer(text)),
  );

  const proposal = z.object({ card: preview }).parse(result).card;

  expect(proposal.summary).toContain("Monday and Thursday");
  const reply = "Monday and Thursday would give you two full days off in between.";
  const { bodies, transport } = recording(yes(), answer(reply));
  const question = { ...input, id: crypto.randomUUID(), message: "Why those days?" };

  expect(await chat(ctx, question, "test", config, transport)).toEqual({
    kind: "reply",
    text: reply,
    card: null,
  });
  expect(bodies[0]).not.toContain(start.id);
  expect(context(bodies[1])).toEqual({
    history: [{ message: input.message, reply: text }],
    pending: { action: { kind: "start", ...start }, summary: proposal.summary, onboarding },
  });
  expect(bodies.join("")).not.toContain(proposal.token);
  expect(await draft({ ...ctx, clock: () => now + 900000 })).toBeNull();
  expect(await draft((await setup("coach-other-user")).ctx)).toBeNull();
  expect(await confirm(ctx, proposal.token, true)).toBe(true);
  expect(await draft(ctx)).toBeNull();
});

it.each(["Ich habe deinen Plan gespeichert.", '{"weight_kg": 81.5, "ok": true}', "   "])(
  "keeps the card with a local fallback for unsafe or empty prose: %s",
  async (bad) => {
    const { ctx } = await setup(crypto.randomUUID());
    const german: typeof ctx = { ...ctx, locale: "de" };
    const input = { id: crypto.randomUUID(), message: "Plan für Montag" };
    const outputs = gateway(toolCall("create_schedule", schedule), answer(bad));
    const result = await chat(german, input, "test", config, outputs);
    const reply = z.object({ text: z.string(), card: preview }).parse(result);

    expect(reply.text).toContain("Übung");
    expect(reply.text).not.toContain(reply.card.summary);
    expect(reply.text).not.toContain(bad);
    expect(await history(db, ctx.userId, now)).toEqual([
      { message: input.message, reply: reply.text },
    ]);
  },
);

it("keeps a safe first sentence and replaces a broken ending without leaking a partial claim", async () => {
  const { ctx } = await setup("coach-plan-partial");
  const input = { id: crypto.randomUUID(), message: "Plan Monday" };
  const why = "Three squat sets keep the session short on Monday.";

  const outputs = gateway(
    sse(toolStream("create_schedule", schedule)),
    streamed(why, " I saved your workout."),
  );

  const got = await events(streamChat(ctx, input, "test", config, outputs));
  const delta = z.object({ text: z.string() });
  const text = delta.parse(got[2]?.data).text + delta.parse(got[3]?.data).text;

  expect(text).toContain(why);
  expect(text).not.toContain("saved");
  expect(text).toContain("?");
  expect(got.at(-1)?.data).toMatchObject({ text, card: { kind: "schedule" } });
  expect(await history(db, ctx.userId, now)).toEqual([{ message: input.message, reply: text }]);
});

it("previews the native MCP plan with checked exercise names and refuses unknown exercises", async () => {
  const { ctx } = await setup("coach-plan-native");

  const propose = (id: string) =>
    card(ctx, {
      kind: "tool",
      name: "create_plan",
      input: JSON.stringify({
        planned_on: day.date,
        title: "Squat day",
        client_request_id: "hidden",
        exercises: [{ exercise_id: id, sets: [{ reps: 6, weight_kg: 50 }] }],
      }),
    });

  const proposal = await propose("barbell-squat");

  expect(proposal?.summary).toContain("Barbell Squat: 1 × 6 · 50 kg");
  expect(proposal?.summary).not.toMatch(/planned_on|exercise_id|hidden|barbell-squat/u);
  expect(await propose("non-existent")).toBeNull();
  expect(await listPlans(db, ctx.userId, null, null, ctx.locale)).toHaveLength(0);
});
