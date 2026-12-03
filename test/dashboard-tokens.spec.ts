import { describe, expect, it } from "vitest";
import {
  appFetch,
  createBrowserToken,
  legacyToken,
  loginSessionCookie,
  TokenListSchema,
  userIdOf,
} from "./auth-flow";
import { setGateDown, setKeyExpiry } from "./gate-flow";

const DAY_MS = 86_400_000;

async function dashboard(session: string): Promise<string> {
  const page = await appFetch("/dashboard", { headers: { Cookie: session } });

  expect(page.status).toBe(200);

  return page.text();
}

async function keyIdOf(token: string): Promise<string> {
  const listed = await appFetch("/api/tokens", { headers: { Authorization: "Bearer " + token } });
  const entry = TokenListSchema.parse(await listed.json()).tokens.find((t) => t.kind === "talos");

  return entry?.id ?? "";
}

describe("dashboard token list", () => {
  it("lists new keys with their expiry and old ft_ tokens with a hint to replace them", async () => {
    const subject = "dash-list";
    const session = await loginSessionCookie({ subject, email: subject + "@example.com" });

    await legacyToken(subject, "Alter Bot");
    const key = await createBrowserToken(session, "Neuer Bot");

    expect(key).toMatch(/^stk_v1_/u);

    const html = await dashboard(session);

    expect(html).toContain("Neuer Bot");
    expect(html).toContain(
      "gültig bis " + new Date(Date.now() + 365 * DAY_MS).toISOString().slice(0, 4),
    );
    expect(html).toContain("Alter Bot");
    expect(html).toContain("alter Token ohne Ablauf, bitte durch einen neuen ersetzen");
    expect(html).not.toContain(key);
  });
});

describe("dashboard key expiry", () => {
  it("warns 30 days before a key expires and marks an expired key", async () => {
    const subject = "dash-expiry";
    const session = await loginSessionCookie({ subject, email: subject + "@example.com" });
    const key = await createBrowserToken(session, "Bald weg");
    const keyId = await keyIdOf(key);

    await setKeyExpiry(keyId, new Date(Date.now() + 40 * DAY_MS).toISOString());
    expect(await dashboard(session)).not.toContain('role="alert"');

    const soon = new Date(Date.now() + 20 * DAY_MS).toISOString();

    await setKeyExpiry(keyId, soon);
    expect(await dashboard(session)).toContain(
      '<strong role="alert">läuft am ' + soon.slice(0, 10) + " ab",
    );

    await setKeyExpiry(keyId, new Date(Date.now() - DAY_MS).toISOString());
    expect(await dashboard(session)).toContain('<strong role="alert">abgelaufen am ');
  });
});

describe("dashboard key revocation", () => {
  it("revokes a key from the dashboard and the key stops working", async () => {
    const subject = "dash-revoke";
    const session = await loginSessionCookie({ subject, email: subject + "@example.com" });
    const key = await createBrowserToken(session, "Weg damit");
    const keyId = await keyIdOf(key);

    const revoke = await appFetch("/tokens/" + keyId + "/revoke", {
      method: "POST",
      headers: { Cookie: session },
    });

    expect(revoke.status).toBe(302);
    expect(await dashboard(session)).toContain("widerrufen am ");

    const after = await appFetch("/api/profile", { headers: { Authorization: "Bearer " + key } });

    expect(after.status).toBe(401);
  });
});

describe("dashboard tokens while the gate is down", () => {
  it("keeps the ft_ tokens listed and says why the new keys are missing while the gate is down", async () => {
    const subject = "dash-down";
    const session = await loginSessionCookie({ subject, email: subject + "@example.com" });

    await legacyToken(subject, "Alter Bot");
    await createBrowserToken(session, "Neuer Bot");

    const userId = await userIdOf(subject);

    await setGateDown(userId, true);
    await setGateDown("dash-down", true);

    const html = await dashboard(session);

    expect(html).toContain("Alter Bot");
    expect(html).not.toContain("Neuer Bot");
    expect(html).toContain('<p role="status">Der Anmeldedienst ist gerade nicht erreichbar.');

    const created = await appFetch("/tokens", {
      method: "POST",
      headers: { Cookie: session, "content-type": "application/x-www-form-urlencoded" },
      body: "name=dash-down",
    });

    expect(created.status).toBe(503);
    expect(await created.text()).toContain("Der Anmeldedienst ist nicht erreichbar");

    await setGateDown(userId, false);
    await setGateDown("dash-down", false);
  });
});
