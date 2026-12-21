import { Hono } from "hono";
import { identityGate } from "../identity-gate";
import { endShare, listShares } from "../shares";
import { snapshot, planData } from "../services/trainer";
import { plansPanel } from "../dashboard/coach-plans";
import { pendingRequests, withdrawRequest } from "../db/share-requests";
import { htmlResponse } from "../http";
import { decisionPage, trainerPage, detailPage } from "../dashboard/trainer";
import type { TrainingEnv } from "./training-support";
import { requestIdSchema, userIdParamSchema } from "../share-schemas";

function missing() {
  return htmlResponse(decisionPage("Freigabe nicht gefunden"), 404);
}

function unavailable() {
  return htmlResponse(decisionPage("Freigaben sind gerade nicht erreichbar."), 503);
}

export function trainerViews() {
  const app = new Hono<TrainingEnv>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get("/trainer", async (c) => {
    const viewer = c.get("userId");
    const gate = identityGate(c.env);
    const db = c.env.DB;
    const shares = await listShares(db, gate, viewer);

    if (shares.kind === "unavailable") return unavailable();

    const rows = await Promise.all(
      shares.value.incoming.map((entry: Parameters<typeof snapshot>[3]) =>
        snapshot(db, gate, viewer, entry, false, c.get("locale")),
      ),
    );

    if (rows.includes("unavailable")) return unavailable();

    const athletes = [];

    for (const row of rows) if (row !== "gone" && row !== "unavailable") athletes.push(row);

    return htmlResponse(
      trainerPage(athletes, await pendingRequests(db, viewer), shares.value.outgoing),
    );
  });

  return app.route("/", details()).route("/", manage());
}

function details() {
  const app = new Hono<TrainingEnv>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get("/trainer/:owner", async (c) => {
    const viewer = c.get("userId");
    const gate = identityGate(c.env);
    const db = c.env.DB;
    const shares = await listShares(db, gate, viewer);

    if (shares.kind === "unavailable") return unavailable();

    const entry = shares.value.incoming.find(
      (item: Readonly<{ user_id: string }>) => item.user_id === c.req.param("owner"),
    );

    if (!entry) return missing();
    const row = await snapshot(db, gate, viewer, entry, true, c.get("locale"));

    if (row === "unavailable") return unavailable();

    if (row === "gone") return missing();

    if (!entry.resources.includes("plans")) return htmlResponse(detailPage(row));
    const data = await planData(db, gate, viewer, entry.user_id, c.get("locale"));

    if (!data.ok) return data.status === 503 ? unavailable() : missing();

    return htmlResponse(
      detailPage(
        row,
        plansPanel({
          owner: entry.user_id,
          ownerName: row.entry.display_name,
          plans: data.plans,
          choices: data.choices,
          templates: data.templates,
          endurance: data.endurance,
        }),
      ),
    );
  });

  return app;
}

function manage() {
  const app = new Hono<TrainingEnv>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post("/trainer/withdraw/:id", async (c) => {
    const id = requestIdSchema.safeParse(c.req.param("id"));

    if (!id.success) return missing();
    const withdrawn = await withdrawRequest(c.env.DB, c.get("userId"), id.data);

    if (!withdrawn) return missing();

    return c.redirect("/trainer", 303);
  });

  for (const side of ["incoming", "outgoing"] as const) {
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
    app.post("/trainer/" + side + "/:id", async (c) => {
      const id = userIdParamSchema.safeParse(c.req.param("id"));

      if (!id.success) return missing();
      const self = c.get("userId");

      const result = await endShare(
        identityGate(c.env),
        side === "incoming" ? id.data : self,
        side === "incoming" ? self : id.data,
      );

      return result.kind === "unavailable" ? unavailable() : c.redirect("/trainer", 303);
    });
  }

  return app;
}
