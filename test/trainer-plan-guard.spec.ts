import { expect, it } from "vitest";
import { z } from "zod";

import { appFetch, loginSessionCookie } from "./auth-flow";
import { planBody } from "./plan-flow";
import { shareUser } from "./share-flow";
import { NOW, sendAt } from "./template-flow";

const ROOT = "/api/shares/requests";
const origin = "http://localhost:8787";
const plans = '{"resources":["plans"]}';

function browser(cookie: string, path: string, method = "GET", body = ""): Promise<Response> {
  const headers = { Cookie: cookie, Origin: origin, "Content-Type": "application/json" };

  return appFetch(path, body === "" ? { headers, method } : { headers, method, body });
}

async function person(subject: string) {
  const user = await shareUser(subject);
  const cookie = await loginSessionCookie({ subject, email: subject + "@example.com" });

  return { ...user, cookie };
}

/** A trainer-athlete link with the plans resource accepted. */
async function linked(prefix: string) {
  const trainer = await person(prefix + "-trainer");
  const athlete = await person(prefix + "-athlete");

  const response = await browser(
    trainer.cookie,
    ROOT,
    "POST",
    JSON.stringify({ resources: ["plans"] }),
  );

  const link = z.object({ id: z.string(), url: z.string() }).parse(await response.json());

  const path = ROOT + "/" + (new URL(link.url).searchParams.get("code") ?? "");

  await browser(athlete.cookie, path + "/accept", "POST", plans);

  return { trainer, athlete, root: `/api/users/${athlete.userId}/plans` };
}

async function authored(trainerToken: string, root: string, day: string) {
  const response = await sendAt(NOW, trainerToken, "POST", root, planBody(day));

  return z.object({ id: z.string(), title: z.string() }).parse(await response.json());
}

it("refuses a started trainer plan for update and delete", async () => {
  const { trainer, athlete, root } = await linked("coach-started");
  const created = await authored(trainer.token, root, "2026-12-04");

  await sendAt(NOW, athlete.token, "POST", "/api/plans/" + created.id + "/start", "{}");

  expect(
    (await sendAt(NOW, trainer.token, "PATCH", root + "/" + created.id, '{"title":"Neu"}')).status,
  ).toBe(404);
  expect((await sendAt(NOW, trainer.token, "DELETE", root + "/" + created.id)).status).toBe(404);

  const plan = z
    .object({ title: z.string(), started_at: z.string().nullable() })
    .parse(await (await sendAt(NOW, athlete.token, "GET", "/api/plans/" + created.id)).json());

  expect(plan.title).toBe(created.title);
  expect(plan.started_at).not.toBeNull();
});

it("applies the move rules to a trainer patch", async () => {
  const { trainer, root } = await linked("coach-move");
  const created = await authored(trainer.token, root, "2026-12-04");

  const move = (day: string) =>
    sendAt(
      NOW,
      trainer.token,
      "PATCH",
      root + "/" + created.id,
      JSON.stringify({ planned_on: day }),
    );

  expect((await move("2026-12-01")).status).toBe(400);
  expect((await move("2026-12-09")).status).toBe(400);
  expect((await move("2026-12-03")).status).toBe(200);
});
