import { Hono } from "hono";
import {
  ownTemplate,
  revokeTemplateLink,
  saveTemplate,
  templateLinks,
  templatesOf,
  trainerCatalog,
} from "../db/trainer-templates";
import { acceptTemplate, shareTemplate, validRotation } from "../services/trainer-templates";
import { templateColumn } from "../trainer-template-schemas";
import { shareCodeSchema } from "../share-schemas";
import { htmlResponse } from "../http";
import { templateEditor } from "../dashboard/template-editor";
import {
  libraryPage,
  templatePage,
  copiedPage,
  templateLinkPage,
} from "../dashboard/trainer-templates";
import { decisionPage } from "../dashboard/trainer";
import type { TrainingEnv } from "./training-support";

const ROOT = "/trainer/templates";

function missing() {
  return htmlResponse(decisionPage("Vorlage oder Link nicht verfügbar"), 404);
}

export function templatePages() {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get(ROOT, async (c) =>
    htmlResponse(libraryPage(await templatesOf(c.env.DB, c.get("userId")))),
  );

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get(ROOT + "/new", async (c) => htmlResponse(templateEditor(await trainerCatalog(c.env.DB))));

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get("/trainer/templates/:id/edit", async (c) => {
    const row = await ownTemplate(c.env.DB, c.get("userId"), c.req.param("id"));

    return row ? htmlResponse(templateEditor(await trainerCatalog(c.env.DB), row)) : missing();
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get("/trainer/templates/:id", async (c) => {
    const owner = c.get("userId");
    const db = c.env.DB;
    const row = await ownTemplate(db, owner, c.req.param("id"));

    if (!row) return missing();

    const [catalog, links] = await Promise.all([
      trainerCatalog(db),
      templateLinks(db, owner, row.id),
    ]);

    return htmlResponse(templatePage(row, catalog, links));
  });

  return app.route("/", saveForms()).route("/", linkForms());
}

function saveForms() {
  const app = new Hono<TrainingEnv>();

  for (const path of [ROOT, ROOT + "/:id"]) {
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
    app.post(path, async (c) => {
      const form = await c.req.parseBody();
      const definition = templateColumn.safeParse(form["definition"]);

      if (!definition.success || !validRotation(definition.data, await trainerCatalog(c.env.DB)))
        return htmlResponse(
          decisionPage(
            "Prüfe deine Eingaben. Jede Übung braucht in allen Einheiten dieselben Zielwerte.",
          ),
          400,
        );

      const id = await saveTemplate(c.env.DB, c.get("userId"), definition.data, c.req.param("id"));

      return id === null ? missing() : c.redirect(ROOT + "/" + id, 303);
    });
  }

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post("/trainer/templates/:id/duplicate", async (c) => {
    const owner = c.get("userId");
    const row = await ownTemplate(c.env.DB, owner, c.req.param("id"));

    if (!row) return missing();
    const title = "Kopie · " + row.definition.title.slice(0, 112);
    const id = await saveTemplate(c.env.DB, owner, { ...row.definition, title });

    return id === null ? missing() : c.redirect(ROOT + "/" + id + "/edit", 303);
  });

  return app;
}

function linkForms() {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post("/trainer/templates/:id/share", async (c) => {
    const owner = c.get("userId");
    const limit = await c.env.OAUTH_REGISTER_LIMIT.limit({ key: "template:" + owner });

    if (!limit.success) return htmlResponse(decisionPage("Bitte warte eine Minute."), 429);
    const id = c.req.param("id");
    const link = await shareTemplate(c.env.DB, owner, id, c.req.url);

    return link ? htmlResponse(templateLinkPage(id, link)) : missing();
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post("/trainer/templates/links/:id/revoke", async (c) => {
    const row = await revokeTemplateLink(c.env.DB, c.get("userId"), c.req.param("id"));

    return row ? c.redirect(ROOT + "/" + row.template_id, 303) : missing();
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post("/trainer/import", async (c) => {
    const code = shareCodeSchema.safeParse((await c.req.parseBody())["code"]);

    if (!code.success) return missing();
    const title = await acceptTemplate(c.env.DB, code.data, c.get("userId"));

    return title === null ? missing() : htmlResponse(copiedPage(title));
  });

  return app;
}
