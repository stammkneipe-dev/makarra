import { Hono } from "hono";

export function createApp(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/health", (c) => c.json({ ok: true }));

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.all("*", (c) =>
    c.json({ error: { code: "not_implemented", message: "Not implemented." } }, 501),
  );

  return app;
}
