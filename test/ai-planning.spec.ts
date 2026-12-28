import { expect, it } from "vitest";
import { z } from "zod";
import { chat } from "../src/services/ai-coach";
import { setup } from "./ai-flow";
import { answer, config, recording, toolCall, yes } from "./ai-stream-flow";

const request = z.object({
  max_tokens: z.number(),
  reasoning: z.object({
    enabled: z.boolean().optional(),
    effort: z.string().optional(),
  }),
});

const prompt = z.object({
  messages: z.tuple([z.object({ role: z.literal("system"), content: z.string() })]).rest(z.json()),
});

function body(raw: string | undefined) {
  return request.parse(JSON.parse(z.string().parse(raw)));
}

it("asks the tool loop for low-effort reasoning and keeps the short calls off", async () => {
  const { ctx } = await setup("ai-planning-reason");
  const { bodies, transport } = recording(yes(), answer("Same split, one more rep."));

  const reply = await chat(
    ctx,
    { id: crypto.randomUUID(), message: "Plan the same upper-body day again" },
    "test",
    config,
    transport,
  );

  expect(reply).toMatchObject({ kind: "reply", card: null });
  expect(bodies).toHaveLength(2);
  expect(body(bodies[0])).toMatchObject({
    max_tokens: 16,
    reasoning: { enabled: false },
  });
  expect(body(bodies[1])).toMatchObject({
    max_tokens: 3000,
    reasoning: { effort: "low" },
  });
});

it("tells the coach to progress a repeated split and to reorder the session", async () => {
  const { ctx } = await setup("ai-planning-rules");
  const { bodies, transport } = recording(yes(), answer("Rows first, then curls."));

  await chat(
    ctx,
    { id: crypto.randomUUID(), message: "Plan upper body B again" },
    "test",
    config,
    transport,
  );

  const system = prompt.parse(JSON.parse(z.string().parse(bodies[1]))).messages[0].content;

  expect(system).toContain("apply double progression instead of copying the numbers");
  expect(system).toContain("add 1 rep per set");
  expect(system).toContain("+2 kg dumbbells, +2.5 kg barbell, or the next machine pin");
  expect(system).toContain("keep the same reps and weight when target reps were missed");
  expect(system).toContain("follow get_exercise_progression");
  expect(system).toContain("Respect user limits, recovery and planned deloads first");
  expect(system).toContain("Never copy logged exercise order blindly");
  expect(system).toContain("warm-up first, then compound pushes, pulls and squats");
  expect(system).toContain("isolation such as arms, rear delts and lateral raises, then core last");
});

it("keeps reasoning off on the wrap-up completion after the tool budget", async () => {
  const { ctx } = await setup("ai-planning-wrap");
  const reads = Array.from({ length: 20 }, () => toolCall("get_profile", "{}"));
  const { bodies, transport } = recording(yes(), ...reads, answer("Keep going."));

  const reply = await chat(
    ctx,
    { id: crypto.randomUUID(), message: "How is it going?" },
    "test",
    config,
    transport,
  );

  expect(reply).toEqual({ kind: "reply", text: "Keep going.", card: null });
  expect(body(bodies[1]).reasoning).toEqual({ effort: "low" });
  expect(body(bodies.at(-1))).toMatchObject({
    max_tokens: 900,
    reasoning: { enabled: false },
  });
});
