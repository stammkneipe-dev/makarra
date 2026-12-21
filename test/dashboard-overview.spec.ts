import { expect, it } from "vitest";
import { appFetch, loginSessionCookie } from "./auth-flow";
import { shareUser } from "./share-flow";
import { createStrength } from "./training-flow";
import { createPlan } from "./plan-flow";
import { addDays, berlinToday } from "../src/domain/dates";

async function person(subject: string) {
  const user = await shareUser(subject);
  const cookie = await loginSessionCookie({ subject, email: subject + "@example.com" });

  return { ...user, cookie };
}

function dashboard(cookie: string) {
  return appFetch("/dashboard", { headers: { Cookie: cookie } });
}

it("puts the next session and the next 7 days before the account", async () => {
  const athlete = await person("dash-priority");

  await createStrength(athlete.token, "2026-12-10");
  const plan = await createPlan(athlete.token, addDays(berlinToday(Date.now()), 1));

  const html = await (await dashboard(athlete.cookie)).text();

  expect(html).toContain("Dein Training");
  expect(html).toContain("Nächste 7 Tage");
  expect(html).toContain(plan.title);
  expect(html.indexOf("Nächste 7 Tage")).toBeLessThan(html.indexOf("Tokens &amp; Verbindungen"));
  expect(html.indexOf('id="api-tokens"')).toBeGreaterThan(html.indexOf('<details class="konto"'));
});

it("keeps an honest empty overview and still lists the tokens", async () => {
  const athlete = await person("dash-empty");
  const html = await (await dashboard(athlete.cookie)).text();

  expect(html).toContain("Noch nichts geplant");
  expect(html).toContain("Nächste 7 Tage");
  expect(html).toContain("Keine Messung");
  expect(html).toContain('id="api-tokens"');
  expect(html).toContain("Tokens &amp; Verbindungen");
});

it("redirects to login without a session", async () => {
  expect((await appFetch("/dashboard")).status).toBe(302);
});
