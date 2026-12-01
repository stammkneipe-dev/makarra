import { Hono } from "hono";
import { z } from "zod";
import { mintApiToken, mintSessionToken, sha256Hex } from "../auth";
import { deleteExpiredHandoffs, insertAppToken, insertHandoff, takeHandoff } from "../db/handoffs";
import { errorBody, validationError } from "../http";
import { zodIssues } from "../schemas";

/** The custom scheme the iOS app registers; ASWebAuthenticationSession catches it. */
export const APP_FINISH_URL = "makarra://auth/finish";

const HANDOFF_TTL_MS = 60_000;

const ExchangeSchema = z.strictObject({
  code: z.string().min(1).max(200),
  device_name: z.string().trim().min(1).max(80).optional(),
});

/**
 * Stores a one-time code for the user and returns the app redirect. The code is a session-strength
 * random value; only its hash is kept, and it is good for one exchange within 60 seconds.
 */
export async function appHandoffRedirect(
  db: Readonly<D1Database>,
  userId: string,
  nowIso: string,
): Promise<string> {
  const code = mintSessionToken();

  await deleteExpiredHandoffs(db, nowIso);
  await insertHandoff(db, {
    codeHash: await sha256Hex(code),
    userId,
    createdAt: nowIso,
    expiresAt: new Date(Date.parse(nowIso) + HANDOFF_TTL_MS).toISOString(),
  });

  return APP_FINISH_URL + "?code=" + encodeURIComponent(code);
}

/** POST /auth/app/exchange: trades the handoff code for an app API token. No auth header. */
export function appLoginRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/auth/app/exchange", async (c) => {
    const body = ExchangeSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid exchange body.", zodIssues(body.error.issues)), 400);

    const nowIso = new Date().toISOString();
    const userId = await takeHandoff(c.env.DB, await sha256Hex(body.data.code), nowIso);

    if (userId === undefined)
      return c.json(errorBody("unauthorized", "The login code is unknown or used."), 401);

    const token = mintApiToken();
    await insertAppToken(c.env.DB, {
      tokenHash: await sha256Hex(token),
      userId,
      name: body.data.device_name ?? "iPhone",
      createdAt: nowIso,
    });

    c.header("Cache-Control", "no-store");

    return c.json({ token }, 200);
  });

  return app;
}
