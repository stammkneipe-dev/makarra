import { Hono } from "hono";
import { z } from "zod";
import { sessionUser } from "../auth";
import {
  importExpiredPage,
  importPage,
  importResultPage,
  importReviewPage,
} from "../dashboard/import";
import { deleteImportBatch } from "../db/imports";
import type { NameMapping } from "../domain/import/plan";
import { IMPORT_SOURCES } from "../domain/import/types";
import { errorBody, htmlResponse } from "../http";
import { IMPORT_MAX_BYTES, commitImport, previewImport } from "../services/workout-import";
import type { CommitOutcome } from "../services/workout-import";

type ImportEnv = { Bindings: Env; Variables: { userId: string } };

const batchSchema = z.string().min(1).max(80);
const sourceSchema = z.enum(IMPORT_SOURCES);

function tooLarge(): Response {
  return htmlResponse(
    importPage("Die Datei ist zu groß. Höchstens 1 MB Text passen in einen Import."),
    413,
  );
}

function decodeFieldName(name: string): string | undefined {
  try {
    return decodeURIComponent(name);
  } catch {
    return undefined;
  }
}

/** The chosen catalog names per unmatched source name, from `map:<url encoded name>` fields. */
function mappingOf(entries: readonly (readonly [string, string])[]): NameMapping {
  const mapping: (readonly [string, string])[] = [];

  for (const [key, value] of entries) {
    if (!key.startsWith("map:")) continue;

    const name = decodeFieldName(key.slice(4));

    if (name !== undefined) mapping.push([name, value]);
  }

  return mapping;
}

/**
 * The web import: upload, review with the exercise mapping, commit (ADR-034). Session cookie for
 * the user, same-origin Origin for every write. The file travels as multipart or pasted text.
 */
export function importRoutes(): Hono<ImportEnv> {
  const app = new Hono<ImportEnv>();

  for (const path of ["/import", "/import/*"]) {
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
    app.use(path, async (c, next) => {
      const session = await sessionUser(c.env.DB, c.req.header("Cookie") ?? null);

      if (session === undefined) return c.redirect("/login");

      if (
        c.req.method !== "GET" &&
        c.req.method !== "HEAD" &&
        c.req.header("Origin") !== new URL(c.req.url).origin
      )
        return c.json(errorBody("forbidden", "Invalid origin."), 403);

      c.set("userId", session.userId);
      await next();
      c.header("Cache-Control", "no-store");
      c.header("Content-Security-Policy", "frame-ancestors 'none'");

      return c.res;
    });
  }

  app.route("/", uploadRoutes());
  app.route("/", commitRoutes());

  return app;
}

function uploadRoutes(): Hono<ImportEnv> {
  const app = new Hono<ImportEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/import", (c) => c.html(importPage()));

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/import/preview", async (c) => {
    const form = await c.req.parseBody();
    const file = form["file"];
    const pasted = z.string().safeParse(form["csv"]);
    const source = sourceSchema.safeParse(form["source"]);
    let text = pasted.success ? pasted.data : "";
    let filename: string | null = null;

    if (file instanceof File) {
      if (file.size > IMPORT_MAX_BYTES) return tooLarge();

      text = await file.text();
      filename = file.name === "" ? null : file.name;
    }

    if (text.trim() === "")
      return htmlResponse(importPage("Bitte eine CSV-Datei wählen oder einfügen."), 400);

    if (new TextEncoder().encode(text).length > IMPORT_MAX_BYTES) return tooLarge();

    const outcome = await previewImport(
      c.env.DB,
      c.get("userId"),
      { source: source.success ? source.data : undefined, filename, text },
      new Date().toISOString(),
    );

    return outcome.ok
      ? c.html(importReviewPage(outcome.review, []))
      : htmlResponse(importPage(outcome.message), 400);
  });

  return app;
}

function commitResponse(outcome: Readonly<CommitOutcome>, mapping: NameMapping): Response {
  if (!outcome.ok && outcome.reason === "expired") return htmlResponse(importExpiredPage(), 400);

  if (!outcome.ok)
    return htmlResponse(
      importReviewPage(
        outcome.review,
        mapping,
        "Diese Übungen kennt der Katalog nicht: " + outcome.names.join(", "),
      ),
      400,
    );

  return htmlResponse(importResultPage(outcome.counts));
}

function commitRoutes(): Hono<ImportEnv> {
  const app = new Hono<ImportEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/import/commit", async (c) => {
    const form = await c.req.parseBody();
    const entries: (readonly [string, string])[] = [];

    for (const [key, value] of Object.entries(form)) {
      const parsed = z.string().safeParse(value);

      if (parsed.success) entries.push([key, parsed.data]);
    }

    const batch = batchSchema.safeParse(form["batch"]);

    if (!batch.success) return htmlResponse(importExpiredPage(), 400);

    const cancel = entries.some(([key, value]) => key === "action" && value === "cancel");

    if (cancel) {
      await deleteImportBatch(c.env.DB, batch.data, c.get("userId"));

      return c.redirect("/import");
    }

    const mapping = mappingOf(entries);

    const outcome = await commitImport(
      c.env.DB,
      c.get("userId"),
      batch.data,
      mapping,
      new Date().toISOString(),
    );

    return commitResponse(outcome, mapping);
  });

  return app;
}
