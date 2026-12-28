import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { z } from "zod";
import {
  configureHub,
  HUB_SECRET,
  hubApi,
  hubFetch,
  hubRequestBody,
  hubRequest,
  hubRequestsOf,
  hubState,
  hubUser,
  refusal,
  resetHub,
} from "./strava-hub-flow";
import { createStrength, seedGlobalExercise } from "./training-flow";

const CountSchema = z.object({ n: z.number() });

async function countRows(sql: string, id: string): Promise<number> {
  const row = await env.DB.prepare(sql).bind(id).first();

  return CountSchema.parse(row).n;
}

function formBody(action: string): string {
  return new URLSearchParams({
    action,
    start_local: "2026-12-21T18:30",
    utc_offset_min: "60",
    elapsed_min: "42",
    visibility: "only_me",
  }).toString();
}

beforeEach(async () => {
  await resetHub();
  await seedGlobalExercise();
});

describe("shared strava hub dashboard", () => {
  it("shows the dashboard panel only when the user can connect", async () => {
    const linked = await hubUser("hub-dashboard");
    const page = await hubFetch({}, "/dashboard", { headers: { Cookie: linked.session } });

    expect(page.status).toBe(200);

    const html = await page.text();

    expect(html).toContain("Strava");
    expect(html).toContain("/strava/disconnect");
    expect(html).toContain("/strava/export");

    const unlinked = await hubUser("hub-dashboard-unlinked", { link: false });

    const hidden = await hubFetch({}, "/dashboard", {
      headers: { Cookie: unlinked.session },
    });

    expect(await hidden.text()).not.toContain("Mit Strava verbinden");
  });
});

describe("shared strava hub export pages", () => {
  it("lists and renders the export pages", async () => {
    const user = await hubUser("hub-pages");
    const session = await createStrength(user.token, "2026-12-21");
    const list = await hubFetch({}, "/strava/export", { headers: { Cookie: user.session } });

    expect(list.status).toBe(200);
    expect(await list.text()).toContain("/strava/export/" + session.id);

    const detail = await hubFetch({}, "/strava/export/" + session.id, {
      headers: { Cookie: user.session },
    });

    expect(detail.status).toBe(200);
    expect(await detail.text()).toContain("Vorschau");
  });

  it("previews and sends from the export page", async () => {
    const user = await hubUser("hub-pages-send");
    const session = await createStrength(user.token, "2026-12-21");
    const path = "/strava/export/" + session.id;

    const headers = {
      Cookie: user.session,
      "content-type": "application/x-www-form-urlencoded",
    };

    const preview = await hubFetch({}, path, {
      method: "POST",
      headers,
      body: formBody("preview"),
    });

    expect(preview.status).toBe(200);
    expect(await preview.text()).toContain("Jetzt senden");

    const sent = await hubFetch({}, path, { method: "POST", headers, body: formBody("send") });

    expect(sent.status).toBe(302);
    expect(sent.headers.get("location")).toBe(path);
    expect(await hubRequestsOf("/v1/activity")).toHaveLength(1);

    const after = await hubFetch({}, path, { headers: { Cookie: user.session } });

    expect(await after.text()).toContain("Gesendet.");
  });
});

describe("shared strava hub disconnect", () => {
  it("clears the hub grant and settles pending exports", async () => {
    const user = await hubUser("hub-disconnect");
    const session = await createStrength(user.token, "2026-12-21");
    const now = new Date().toISOString();

    await env.DB.prepare(
      "INSERT INTO strava_exports" +
        " (id, user_id, session_id, sport_type, visibility, status, strava_activity_id, created_at, updated_at)" +
        " VALUES ('hub-pending', ?1, ?2, 'WeightTraining', 'only_me', 'pending', NULL, ?3, ?3)",
    )
      .bind(user.userId, session.id, now)
      .run();

    const response = await hubApi({}, user.token, "DELETE", "/api/strava/connection");

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ disconnected: true });

    const request = await hubRequest("/v1/disconnect");

    expect(request.authorization).toBe("Bearer " + HUB_SECRET);
    expect(await hubRequestBody("/v1/disconnect")).toEqual({ subject: user.orySubject });

    const row = z
      .object({ status: z.string(), strava_activity_id: z.string().nullable() })
      .parse(
        await env.DB.prepare(
          "SELECT status, strava_activity_id FROM strava_exports WHERE id = 'hub-pending'",
        ).first(),
      );

    expect(row).toEqual({ status: "unknown", strava_activity_id: null });
  });
});

describe("shared strava hub browser disconnect", () => {
  it("redirects the browser disconnect through the hub", async () => {
    const user = await hubUser("hub-disconnect-page");

    const response = await hubFetch({}, "/strava/disconnect", {
      method: "POST",
      headers: { Cookie: user.session },
    });

    expect(response.status).toBe(302);
    expect(response.headers.get("location")).toBe("/dashboard?strava=disconnected#konto");
    expect(await hubRequestsOf("/v1/disconnect")).toHaveLength(1);
    expect((await hubState()).connected).toBe(false);
  });

  it("reports a failed hub disconnect instead of claiming success", async () => {
    const user = await hubUser("hub-disconnect-fail");

    await configureHub({ disconnectHttp: 503 });

    const response = await hubApi({}, user.token, "DELETE", "/api/strava/connection");

    expect(await refusal(response)).toEqual({ status: 502, reason: "strava_unavailable" });
  });
});

describe("shared strava hub account deletion", () => {
  it("clears the hub grant before deleting the account", async () => {
    const user = await hubUser("hub-account-delete");

    const deleted = await hubApi(
      {},
      user.token,
      "DELETE",
      "/api/account",
      JSON.stringify({ email: "hub-account-delete@example.com" }),
    );

    expect(deleted.status).toBe(200);

    const request = await hubRequest("/v1/disconnect");

    expect(await hubRequestBody("/v1/disconnect")).toEqual({ subject: user.orySubject });
    expect(request.authorization).toBe("Bearer " + HUB_SECRET);
    expect(await countRows("SELECT count(*) AS n FROM users WHERE id = ?1", user.userId)).toBe(0);
  });

  it("deletes the account even when the hub disconnect fails", async () => {
    const user = await hubUser("hub-account-delete-fail");

    await configureHub({ disconnectHttp: 503 });

    const deleted = await hubApi(
      {},
      user.token,
      "DELETE",
      "/api/account",
      JSON.stringify({ email: "hub-account-delete-fail@example.com" }),
    );

    expect(deleted.status).toBe(200);
    expect(await hubRequestsOf("/v1/disconnect")).toHaveLength(1);
    expect(await countRows("SELECT count(*) AS n FROM users WHERE id = ?1", user.userId)).toBe(0);
  });
});
