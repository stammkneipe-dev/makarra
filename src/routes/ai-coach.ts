import { createMiddleware } from "hono/factory";
import { Hono } from "hono";
import { z } from "zod";
import { sessionUser } from "../auth";
import { clearHistory, consent, consented, history, remaining } from "../db/ai-coach";
import { identityGate } from "../identity-gate";
import { confirm } from "../services/ai-actions";
import { chat, messageSchema } from "../services/ai-coach";
import { client, profile, provider } from "../services/ai-provider";
import type { TrainingEnv, Clock } from "./training-support";
import { localeMiddleware, requireUser } from "./training-support";

export function aiCoachRoutes(clock: Clock): Hono<TrainingEnv> {
  const auth = createMiddleware<TrainingEnv>(
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono context is mutable.
    async (c, next) => {
      c.header("Cache-Control", "no-store");

      if (c.req.header("Authorization") !== undefined) return requireUser(c, next);
      const user = await sessionUser(c.env.DB, c.req.header("Cookie") ?? null);

      if (!user) return c.json({ error: { code: "unauthorized" } }, 401);

      if (c.req.method !== "GET" && c.req.header("Origin") !== new URL(c.req.url).origin)
        return c.json({ error: { code: "forbidden" } }, 403);
      c.set("userId", user.userId);

      return localeMiddleware(c, next);
    },
  );

  const app = new Hono<TrainingEnv>();
  app.use("*", auth);
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono context is mutable.
  app.get("/status", async (c) => {
    const user = c.get("userId");
    const config = provider(c.env, user);
    const info = config ? profile(config) : null;
    const quota = await remaining(c.env.DB, user, clock());

    return c.json({
      provider: info,
      available: info !== null && quota > 0,
      remaining: quota,
      consent: info !== null && (await consented(c.env.DB, user, info.id)),
    });
  });
  app.route("/", preferences(clock));

  return app;
}

function preferences(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono context is mutable.
  app.delete("/consent", async (c) => {
    await consent(c.env.DB, c.get("userId"), null, clock());

    return c.json({ ok: true });
  });
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono context is mutable.
  app.delete("/history", async (c) => {
    await clearHistory(c.env.DB, c.get("userId"));

    return c.json({ ok: true });
  });
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono context is mutable.
  app.get("/history", async (c) =>
    c.json({ turns: await history(c.env.DB, c.get("userId"), clock()) }),
  );
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono context is mutable.
  app.put("/consent", async (c) => {
    const user = c.get("userId");
    const config = provider(c.env, user);

    const input = z
      .strictObject({ provider: z.string() })
      .safeParse(await c.req.json().catch(() => null));

    if (!config || !input.success || input.data.provider !== profile(config).id)
      return c.json({ ok: false }, 409);
    await consent(c.env.DB, user, input.data.provider, clock());

    return c.json({ ok: true });
  });
  app.route("/", operations(clock));

  return app;
}

function operations(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  for (const operation of ["messages", "confirm", "dismiss"]) {
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono context is mutable.
    app.post("/" + operation, async (c) => {
      const userId = c.get("userId");
      const db = c.env.DB;
      const config = provider(c.env, userId);

      if (!config)
        return c.json(
          { error: { code: "coach_offline", reason: "provider_error", retryAfter: 60 } },
          503,
        );
      const id = profile(config).id;

      const allowed = await consented(db, userId, id);

      if (!allowed) return c.json({ error: { code: "consent_required" } }, 409);
      const ctx = { userId, db, locale: c.get("locale"), clock, gate: identityGate(c.env) };
      const body = await c.req.json<unknown>().catch(() => null);

      if (operation !== "messages") {
        const token = z.strictObject({ token: z.uuid() }).safeParse(body);

        if (!token.success) return c.json({ ok: false }, 400);
        const ok = await confirm(ctx, token.data.token, operation === "dismiss");

        return c.json({ ok }, ok ? 200 : 409);
      }

      const input = messageSchema.safeParse(body);

      if (!input.success) return c.json({ error: { code: "validation" } }, 400);
      const result = await chat(ctx, input.data, id, client(config));

      if (result.kind === "offline") {
        const retryAfter = result.retryAfter ?? 60;
        c.header("Retry-After", String(retryAfter));

        return c.json({ error: { code: "coach_offline", reason: result.reason, retryAfter } }, 503);
      }

      return c.json(result);
    });
  }

  return app;
}
