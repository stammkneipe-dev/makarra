import { Hono } from "hono";
import { deleteUser, findProfile, findUser, listIdentities } from "../db/account";
import { allBodyweight } from "../db/bodyweight";
import { ownExercises } from "../db/exercises";
import { allPlans } from "../db/plans";
import { allSessions } from "../db/sessions";
import { validationError } from "../http";
import { accountDeleteSchema, zodIssues } from "../schemas";
import type { AccountExport } from "../types";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

async function accountExport(
  db: Readonly<D1Database>,
  userId: string,
): Promise<AccountExport | undefined> {
  const [user, profile, identities, exercises, sessions, bodyweight, plans] = await Promise.all([
    findUser(db, userId),
    findProfile(db, userId),
    listIdentities(db, userId),
    ownExercises(db, userId),
    allSessions(db, userId),
    allBodyweight(db, userId),
    allPlans(db, userId),
  ]);

  if (user === undefined || profile === undefined) return undefined;

  return { user, profile, identities, exercises, sessions, bodyweight, plans };
}

export function accountRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/export", async (c) => {
    const document = await accountExport(c.env.DB, c.get("userId"));

    if (document === undefined) return c.json(notFound("account"), 404);

    c.header("Cache-Control", "no-store");

    return c.json(document);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/account", async (c) => {
    const userId = c.get("userId");
    const body = accountDeleteSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid account delete.", zodIssues(body.error.issues)), 400);

    const user = await findUser(c.env.DB, userId);

    if (user === undefined) return c.json(notFound("account"), 404);

    if (body.data.email !== user.email)
      return c.json(
        validationError("The email does not match the account.", [
          { path: "email", message: "Must equal the account email." },
        ]),
        400,
      );

    await deleteUser(c.env.DB, userId);

    return c.json({ deleted: true, id: userId });
  });

  return app;
}
