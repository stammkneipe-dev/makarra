import { env } from "cloudflare:workers";
import { expect, it } from "vitest";
import { z } from "zod";
import { appFetch, loginSessionCookie } from "./auth-flow";
import { shareUser } from "./share-flow";
import { send, createStrength } from "./training-flow";
import { createPlan, planBody } from "./plan-flow";
import { structured, toolErrorCode } from "./mcp-flow";
import { setGateDown } from "./gate-flow";

const ROOT = "/api/shares/requests";
const origin = "http://localhost:8787";
const training = '{"resources":["training"]}';
const plans = '{"resources":["plans"]}';

function browser(cookie: string, path: string, method = "GET", body = "") {
  const headers = {
    Cookie: cookie,
    Origin: origin,
    "Content-Type": body.startsWith("{") ? "application/json" : "application/x-www-form-urlencoded",
  };

  return appFetch(path, body === "" ? { headers, method } : { headers, method, body });
}

async function person(subject: string) {
  const user = await shareUser(subject);
  const cookie = await loginSessionCookie({ subject, email: subject + "@example.com" });

  return { ...user, cookie };
}

async function pair(prefix: string, resources = training) {
  const trainer = await person(prefix + "-trainer");
  const athlete = await person(prefix + "-athlete");
  const response = await browser(trainer.cookie, ROOT, "POST", resources);
  expect(response.status).toBe(201);
  const link = z.object({ id: z.string(), url: z.string() }).parse(await response.json());
  const code = new URL(link.url).searchParams.get("code") ?? "";

  return {
    trainer,
    athlete,
    link,
    code,
    path: ROOT + "/" + code,
    detail: "/trainer/" + athlete.userId,
  };
}

it("keeps the code across login and grants only selected reads after same-origin POST", async () => {
  const { trainer, athlete, link, code, path, detail } = await pair(
    "coach-read",
    '{"resources":["training","bodyweight"]}',
  );

  await createStrength(athlete.token, "2026-12-10");
  expect((await browser(trainer.cookie, detail)).status).toBe(404);
  expect(await (await browser(trainer.cookie, "/trainer")).text()).toContain("Noch keine Sportler");
  expect((await browser(trainer.cookie, path + "/accept", "POST", training)).status).toBe(404);
  expect((await appFetch(link.url)).headers.get("set-cookie")).toContain("ft_share=");
  expect(await (await browser(athlete.cookie, path)).json()).toMatchObject({
    email: "coach-read-trainer@example.com",
  });
  const html = await (await browser(athlete.cookie, link.url)).text();
  expect(html).toContain("Körpergewicht");
  expect(html).toContain("nur lesen, nicht ändern");
  expect(html).not.toContain("Einheiten für dich anlegen");
  expect(html).not.toContain('value="plans"');
  const body = `code=${code}&decision=accept&resources=training`;
  expect(
    (
      await appFetch("/share/request", {
        method: "POST",
        headers: { Cookie: athlete.cookie },
        body,
      })
    ).status,
  ).toBe(403);
  expect((await browser(athlete.cookie, "/share/request", "POST", body)).status).toBe(200);
  expect((await browser(athlete.cookie, path + "/accept", "POST", training)).status).toBe(404);
  expect(await (await browser(trainer.cookie, detail)).text()).toContain("Wochenübersicht");
  const list = await (await browser(trainer.cookie, "/trainer")).text();
  expect(list).toContain("2026-12-10");
  expect(list).not.toContain("Gewichtsverlauf");
  expect((await send(trainer.token, "GET", `/api/users/${athlete.userId}/bodyweight`)).status).toBe(
    404,
  );
});

it("creates and revokes a plan grant through browser forms without JavaScript", async () => {
  const trainer = await person("coach-web-trainer");
  const athlete = await person("coach-web-athlete");
  expect((await appFetch("/trainer")).status).toBe(302);
  expect((await send(trainer.token, "POST", ROOT, plans)).status).toBe(401);

  const response = await browser(
    trainer.cookie,
    "/trainer/requests",
    "POST",
    "resources=training&resources=plans",
  );

  expect(response.headers.get("cache-control")).toBe("no-store");
  const html = await response.text();
  expect(html).toContain("Link kopieren");

  const code = z
    .string()
    .length(43)
    .parse(/accept\?code=([A-Za-z0-9_-]+)/u.exec(html)?.[1]);

  const consent = await (await browser(athlete.cookie, "/share/accept?code=" + code)).text();
  expect(consent).toContain("Die Pläne bleiben bei dir");
  expect(
    (
      await browser(
        athlete.cookie,
        "/share/request",
        "POST",
        "code=" + code + "&decision=accept&resources=plans",
      )
    ).status,
  ).toBe(200);
  const path = "/trainer/" + athlete.userId;

  const body =
    "title=Beine&planned_on=2026-12-19&exercise_id=barbell-squat&reps=8&weight=50&sets=3";

  expect((await browser(trainer.cookie, path + "/plans", "POST", body)).status).toBe(303);
  expect(await (await browser(trainer.cookie, path)).text()).toContain("Beine");
  expect(
    (await browser(athlete.cookie, "/trainer/outgoing/" + trainer.userId, "POST")).status,
  ).toBe(303);
  expect((await browser(trainer.cookie, path + "/plans", "POST", body)).status).toBe(404);
});

it("undoes the first grant before a failed second write can be retried", async () => {
  const both = '{"resources":["training","plans"]}';
  const { trainer, athlete, path, code } = await pair("coach-retry", both);
  const second = `"namespace":"MakarraPlans","object":"${athlete.userId}"`;
  const body = `code=${code}&decision=accept&resources=training&resources=plans`;
  await setGateDown(second, true);

  try {
    const response = await browser(athlete.cookie, "/share/request", "POST", body);
    expect(response.status).toBe(503);
    expect(await response.text()).toContain("denselben Link später erneut");
    expect(await structured(trainer.token, "list_athletes", "{}")).toEqual({ athletes: [] });
  } finally {
    await setGateDown(second, false);
  }

  expect((await browser(athlete.cookie, path + "/accept", "POST", both)).status).toBe(204);
  expect(await structured(trainer.token, "list_athletes", "{}")).toMatchObject({
    athletes: [{ user_id: athlete.userId, resources: ["training", "plans"] }],
  });
});

it("declines once and rejects added areas", async () => {
  const { athlete, path, trainer } = await pair("coach-decline");
  expect((await browser(athlete.cookie, path + "/accept", "POST", plans)).status).toBe(404);
  expect((await browser(athlete.cookie, path + "/decline", "POST")).status).toBe(204);
  expect((await browser(athlete.cookie, path)).status).toBe(404);
  expect(await structured(trainer.token, "list_athletes", "{}")).toEqual({ athletes: [] });
});

it("withdraws by id only as creator and hides expired links", async () => {
  const { trainer, athlete, path, link, code } = await pair("coach-withdraw");
  const pending = ROOT + "/pending/" + link.id;
  const links = await (await browser(trainer.cookie, ROOT)).text();
  expect(links).toContain(link.id);
  expect(links).not.toContain(code);
  expect((await browser(athlete.cookie, pending, "DELETE")).status).toBe(404);
  expect((await browser(trainer.cookie, pending, "DELETE")).status).toBe(204);
  expect((await browser(athlete.cookie, path)).status).toBe(404);
  const second = await pair("coach-expired");
  await env.DB.prepare("UPDATE share_requests SET expires_at='2000' WHERE id=?")
    .bind(second.link.id)
    .run();
  expect(
    (await browser(second.athlete.cookie, second.path + "/accept", "POST", training)).status,
  ).toBe(404);
});

it("manages only authored plans and fails closed", async () => {
  const { trainer, athlete, path, detail, link } = await pair("coach-write", plans);
  const consentHtml = await (await browser(athlete.cookie, link.url)).text();
  expect(consentHtml).toContain("Einheiten für dich anlegen");
  expect(consentHtml).toContain("Gestartete und erledigte Trainings bleiben deine");
  const root = `/api/users/${athlete.userId}/plans`;
  const body = planBody("2026-12-23");
  const own = await createPlan(athlete.token, "2026-12-22");
  expect((await send(trainer.token, "POST", root, body)).status).toBe(404);
  expect((await browser(athlete.cookie, path + "/accept", "POST", plans)).status).toBe(204);
  expect(await (await browser(trainer.cookie, detail)).text()).toContain("Plan erstellen");
  const response = await send(trainer.token, "POST", root, body);
  expect(response.status).toBe(201);

  const created = z
    .object({ id: z.string(), created_by_user_id: z.string(), created_by_name: z.string() })
    .parse(await response.json());

  expect(created.created_by_user_id).toBe(trainer.userId);
  const title = '{"title":"Neuer Titel"}';
  expect((await send(trainer.token, "PATCH", root + "/" + own.id, title)).status).toBe(404);
  expect((await send(trainer.token, "DELETE", root + "/" + own.id)).status).toBe(404);
  expect((await send(trainer.token, "PATCH", root + "/" + created.id, title)).status).toBe(200);
  expect((await send(trainer.token, "DELETE", root + "/" + created.id)).status).toBe(200);
  await setGateDown(athlete.userId, true);

  try {
    expect((await send(trainer.token, "POST", root, body)).status).toBe(503);
  } finally {
    await setGateDown(athlete.userId, false);
  }
});

it.each(["done", "skipped"])("keeps %s plans read-only for their trainer", async (status) => {
  const { trainer, athlete, path, detail } = await pair("coach-history-" + status, plans);
  await browser(athlete.cookie, path + "/accept", "POST", plans);
  const root = `/api/users/${athlete.userId}/plans`;
  const response = await send(trainer.token, "POST", root, planBody("2026-12-22"));
  const { id } = z.object({ id: z.string() }).parse(await response.json());
  const history = "/api/plans/" + id;
  const item = root + "/" + id;
  const args = JSON.stringify({ owner: athlete.userId, id });
  expect((await send(athlete.token, "PATCH", history, JSON.stringify({ status }))).status).toBe(
    200,
  );
  expect((await send(trainer.token, "PATCH", item, '{"title":"Changed"}')).status).toBe(404);
  expect((await send(trainer.token, "DELETE", item)).status).toBe(404);
  expect(await toolErrorCode(trainer.token, "delete_plan", args)).toBe("not_found");
  expect(await (await send(athlete.token, "GET", history)).json()).toMatchObject({
    status,
    title: "Oberkörper A",
  });
  expect(await (await browser(trainer.cookie, detail)).text()).not.toContain("Plan löschen");
});

it("scopes MCP plans to the trainer and leaves them with the athlete after revocation", async () => {
  const { trainer, athlete, path } = await pair("coach-mcp", plans);
  const root = `/api/users/${athlete.userId}/plans`;
  const body = planBody("2026-12-23");
  const own = await createPlan(athlete.token, "2026-12-22");
  expect((await browser(athlete.cookie, path + "/accept", "POST", plans)).status).toBe(204);

  const args = JSON.stringify({
    owner: athlete.userId,
    ...z.looseObject({}).parse(JSON.parse(body)),
  });

  const plan = z
    .object({ id: z.string() })
    .parse(await structured(trainer.token, "create_plan", args));

  const owner = JSON.stringify({ owner: athlete.userId });
  expect(await structured(trainer.token, "list_plans", owner)).toMatchObject({
    plans: [{ id: plan.id }],
  });
  expect(await structured(trainer.token, "list_athletes", "{}")).toMatchObject({
    athletes: [{ user_id: athlete.userId, resources: ["plans"] }],
  });
  expect(
    await toolErrorCode(
      trainer.token,
      "delete_plan",
      JSON.stringify({ owner: athlete.userId, id: own.id }),
    ),
  ).toBe("not_found");

  const other = z
    .object({ id: z.string() })
    .parse(await structured(trainer.token, "create_plan", args));

  expect(
    await toolErrorCode(
      trainer.token,
      "delete_plan",
      JSON.stringify({ owner: athlete.userId, id: other.id }),
    ),
  ).toBe("ok");

  expect(
    (await send(athlete.token, "DELETE", "/api/shares/outgoing/" + trainer.userId)).status,
  ).toBe(200);
  expect(await toolErrorCode(trainer.token, "create_plan", args)).toBe("not_found");
  expect((await send(trainer.token, "DELETE", root + "/" + plan.id)).status).toBe(404);
  expect((await send(athlete.token, "GET", "/api/plans/" + plan.id)).status).toBe(200);
});
