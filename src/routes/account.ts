import { Hono } from "hono";
import { deleteUser, findUser } from "../db/account";
import { accountExport } from "../db/account-export";
import { errorBody, validationError } from "../http";
import { forgetUserAccess } from "../services/account-cleanup";
import { disconnectStravaIfConfigured } from "../services/strava-tokens";
import { deleteUserPhotos } from "../services/photos";
import { EXPORT_RETRY_AFTER_SECONDS, exportRefusal } from "./export-limit";
import { accountDeleteSchema, zodIssues } from "../schemas";
import type { TrainingEnv } from "./training-support";

export function accountRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", exportRoutes());
  app.route("/", accountDeleteRoutes());

  return app;
}

function exportRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/export", async (c) => {
    const refusal = await exportRefusal(c.env.EXPORT_LIMIT, c.get("userId"));

    if (refusal !== undefined) {
      c.header("Retry-After", EXPORT_RETRY_AFTER_SECONDS);

      return c.json(refusal, 429);
    }

    const document = await accountExport(c.env.DB, c.get("userId"), c.get("locale"));

    if (document === undefined) return c.json(errorBody("not_found", "No such account."), 404);

    c.header("Cache-Control", "no-store");

    return c.json(document);
  });

  return app;
}

function accountDeleteRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/account", async (c) => {
    const userId = c.get("userId");
    const body = accountDeleteSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid account delete.", zodIssues(body.error.issues)), 400);

    const user = await findUser(c.env.DB, userId);

    if (user === undefined) return c.json(errorBody("not_found", "No such account."), 404);

    if (body.data.email !== user.email)
      return c.json(
        validationError("The email does not match the account.", [
          { path: "email", message: "Must equal the account email." },
        ]),
        400,
      );

    // Strava first: revoke the grant while the encrypted token still exists, then the D1
    // cascade removes the connection and every export record with the account.
    await disconnectStravaIfConfigured(c.env, userId);

    // The private photo bytes go with the account; a row without an object (or the reverse)
    // would be the worse leftover, so this runs before the D1 delete.
    await deleteUserPhotos(c.env, userId);
    await deleteUser(c.env.DB, userId);
    // Best effort and after the D1 delete: an orphaned tuple grants nothing, the id never returns,
    // a Talos key without its D1 user gets a 401, and revoked OAuth grants end MCP refresh tokens. Tier tuples stay: billing owns them, and they
    // belong to the stammkneipe.dev (Ory) identity, which outlives the Makarra account.
    await forgetUserAccess(c.env, userId);

    return c.json({ deleted: true, id: userId });
  });

  return app;
}
