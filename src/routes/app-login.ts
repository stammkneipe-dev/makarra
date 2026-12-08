import { Hono } from "hono";
import { z } from "zod";
import { mintApiToken, mintSessionToken, sha256Hex } from "../auth";
import type { Handoff } from "../db/handoffs";
import { deleteExpiredHandoffs, insertAppToken, insertHandoff, takeHandoff } from "../db/handoffs";
import type { AppClient } from "../db/users";
import { errorBody, unavailableBody, validationError } from "../http";
import type { GateResult, IdentityGate } from "../identity-gate";
import { identityGate } from "../identity-gate";
import { zodIssues } from "../schemas";
import { issueTalosKey } from "../talos";

/**
 * The custom scheme both apps register; ASWebAuthenticationSession on iOS and the Custom Tab
 * redirect on Android catch it.
 */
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
  client: AppClient,
  nowIso: string,
): Promise<string> {
  const code = mintSessionToken();

  await deleteExpiredHandoffs(db, nowIso);
  await insertHandoff(db, {
    codeHash: await sha256Hex(code),
    userId,
    client,
    createdAt: nowIso,
    expiresAt: new Date(Date.parse(nowIso) + HANDOFF_TTL_MS).toISOString(),
  });

  return APP_FINISH_URL + "?code=" + encodeURIComponent(code);
}

/** iOS keeps the `ft_` app token it has always had; only its SHA-256 hash is stored. */
async function iosToken(
  db: Readonly<D1Database>,
  userId: string,
  deviceName: string | undefined,
  nowIso: string,
): Promise<string> {
  const token = mintApiToken();

  await insertAppToken(db, {
    tokenHash: await sha256Hex(token),
    userId,
    name: deviceName ?? "iPhone",
    createdAt: nowIso,
  });

  return token;
}

/** The app's credential for the login (ADR-023): `ft_` for iOS, an `stk_v1_` Talos key for Android. */
async function appCredential(
  db: Readonly<D1Database>,
  gate: IdentityGate,
  handoff: Handoff,
  deviceName: string | undefined,
  nowIso: string,
): Promise<GateResult<string>> {
  if (handoff.client === "ios")
    return { kind: "ok", value: await iosToken(db, handoff.userId, deviceName, nowIso) };

  const issued = await issueTalosKey(gate, handoff.userId, deviceName ?? "Android");

  return issued.kind === "ok" ? { kind: "ok", value: issued.value.secret } : issued;
}

/** POST /auth/app/exchange: trades the handoff code for an app API key. No auth header. */
export function appLoginRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/auth/app/exchange", async (c) => {
    const body = ExchangeSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid exchange body.", zodIssues(body.error.issues)), 400);

    const nowIso = new Date().toISOString();
    const handoff = await takeHandoff(c.env.DB, await sha256Hex(body.data.code), nowIso);

    if (handoff === undefined)
      return c.json(errorBody("unauthorized", "The login code is unknown or used."), 401);

    const credential = await appCredential(
      c.env.DB,
      identityGate(c.env),
      handoff,
      body.data.device_name,
      nowIso,
    );

    c.header("Cache-Control", "no-store");

    if (credential.kind === "unavailable") return c.json(unavailableBody(), 503);

    return c.json({ token: credential.value }, 200);
  });

  return app;
}
