import { describe, expect, it } from "vitest";
import { z } from "zod";

import { appFetch, cookieOf } from "./auth-flow";
import { authorizePath, registerClient } from "./oauth-flow";
import {
  bearer,
  confirmSignup,
  handoffCodeOf,
  LEGACY_ONLY,
  locationHeader,
  MIGRATION,
  ORY_ONLY,
  sessionOf,
  signupOf,
  stageFetch,
  stageLogin,
} from "./ory-flow";

const ExchangeSchema = z.strictObject({ token: z.string().regex(/^ft_[A-Za-z0-9_-]{43}$/u) });

describe("ios handoff through ory", () => {
  it("still ends in an ft_ app token", async () => {
    const identity = { subject: "ory-ios", email: "ios@example.com" };
    const callback = await stageLogin(ORY_ONLY, "ory", identity, { query: "?client=ios" });
    const code = handoffCodeOf(callback);

    expect(code).not.toBe("");
    expect(sessionOf(callback)).toBe("");

    const exchanged = await appFetch("/auth/app/exchange", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ code, device_name: "iPhone" }),
    });

    expect(exchanged.status).toBe(200);

    const { token } = ExchangeSchema.parse(await exchanged.json());

    expect((await appFetch("/api/profile", bearer(token))).status).toBe(200);
  });

  it("keeps client=ios through the signup confirmation", async () => {
    const identity = { subject: "ory-ios-new", email: "ios-new@example.com" };
    const callback = await stageLogin(MIGRATION, "ory", identity, { query: "?client=ios" });
    const confirmed = await confirmSignup(MIGRATION, signupOf(callback));

    expect(handoffCodeOf(confirmed)).not.toBe("");
  });
});

describe("mcp authorize through ory", () => {
  it("reaches the consent page after an ory login", async () => {
    const path = await authorizePath(await registerClient("Claude via Ory"));
    const first = await stageFetch(ORY_ONLY, path);

    expect(locationHeader(first)).toBe("/auth/oidc/ory/start");

    const pending = cookieOf(first.headers.getSetCookie(), "ft_oauth");
    const identity = { subject: "ory-mcp", email: "mcp@example.com" };
    const callback = await stageLogin(ORY_ONLY, "ory", identity, { cookie: pending });

    expect(locationHeader(callback)).toBe(path);

    const consent = await stageFetch(ORY_ONLY, path, "GET", sessionOf(callback));

    expect(consent.status).toBe(200);
    expect(await consent.text()).toContain("Claude via Ory");
  });
});

describe("access alias", () => {
  it("sends the old start path to ory with the same query once access is gone", async () => {
    const response = await stageFetch(ORY_ONLY, "/auth/oidc/access/start?client=ios");

    expect(response.status).toBe(302);
    expect(locationHeader(response)).toBe("/auth/oidc/ory/start?client=ios");
  });

  it("stays off while access is configured", async () => {
    const during = await stageFetch(MIGRATION, "/auth/oidc/access/start");

    expect(new URL(locationHeader(during)).port).toBe("8789");
    expect((await stageFetch(LEGACY_ONLY, "/auth/oidc/ory/start")).status).toBe(404);
  });

  it("stays off without the alias setting", async () => {
    const vars = { ...ORY_ONLY, OIDC_PROVIDER_ALIASES: "" };

    expect((await stageFetch(vars, "/auth/oidc/access/start")).status).toBe(404);
  });

  it("stays off while its target is not configured", async () => {
    const vars = { ...ORY_ONLY, OIDC_PROVIDERS: "test" };

    expect((await stageFetch(vars, "/auth/oidc/access/start")).status).toBe(404);
  });
});

describe("login page", () => {
  it("offers the generic sign-in after the switch", async () => {
    const page = await (await stageFetch(ORY_ONLY, "/login")).text();

    expect(page).toContain("Anmelden oder registrieren");
    expect(page).not.toContain("Mit stammkneipe-Konto anmelden");
    expect(page).toContain("Apple, Google, Codeberg oder E-Mail-Code");
    expect(page).not.toContain("/auth/oidc/access/start");
  });

  it("explains errors without technical terms", async () => {
    const page = await (await stageFetch(ORY_ONLY, "/login?error=provider")).text();

    expect(page).toContain("Dein Anbieter hat die Anmeldung nicht bestätigt");
    expect(page).not.toContain("OIDC");
  });
});
