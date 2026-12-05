import { Hono } from "hono";
import { z } from "zod";
import { billingRedeem } from "../billing";
import { requestLocale } from "../domain/locale";
import { validationError } from "../http";
import { zodIssues } from "../schemas";
import type { CodeRedemption } from "../types";
import { applyProgram, refusalOf, subjectOf, UNAVAILABLE } from "./code-support";
import type { TrainingEnv } from "./training-support";
import { requireUser } from "./training-support";

const redeemBodySchema = z.object({ code: z.string().trim().min(1).max(64) });

/** `POST /api/codes/redeem`: billing checks the code, Makarra applies a program grant. */
export function codeRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.use("/api/codes/*", requireUser);

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/codes/redeem", async (c) => {
    c.header("Cache-Control", "private, no-store");

    const body = redeemBodySchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid code.", zodIssues(body.error.issues)), 400);

    const userId = c.get("userId");
    const subject = await subjectOf(c.env.DB, c.env.OIDC_ORY_ISSUER, userId);
    const answer = await billingRedeem(c.env, subject, body.data.code);

    if (answer.kind === "unavailable") return c.json(UNAVAILABLE.body, UNAVAILABLE.status);

    if (answer.kind === "refused") {
      const refused = refusalOf(answer.reason);

      return c.json(refused.body, refused.status);
    }

    if (answer.kind === "link") {
      const link: CodeRedemption = { kind: "link", url: answer.url, label: answer.label };

      return c.json(link);
    }

    const locale = requestLocale(undefined, c.req.header("Accept-Language"));
    const applied = await applyProgram(c.env.DB, userId, answer, locale);

    if (applied.kind === "refused") return c.json(applied.refusal.body, applied.refusal.status);

    return c.json(applied.value);
  });

  return app;
}
