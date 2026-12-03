import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import {
  appFetch,
  cookieOf,
  createBrowserToken,
  driveAuthorize,
  driveLogin,
  loginSessionCookie,
  rowCount,
  setCookieOf,
  TokenCreatedSchema,
  TokenListSchema,
} from "./auth-flow";

describe("oidc login flow", () => {
  it("logs in through the real provider flow and reaches the dashboard", async () => {
    const { callback } = await driveLogin({ subject: "flow-user", email: "athlet@example.com" });
    expect(callback.status).toBe(302);
    expect(callback.headers.get("location")).toBe("/dashboard");

    const setCookie = setCookieOf(callback.headers.getSetCookie(), "ft_session");
    expect(setCookie).toContain("HttpOnly");
    expect(setCookie).toContain("SameSite=Lax");
    expect(setCookie).toContain("Path=/");
    expect(setCookie).toContain("Max-Age=2592000");
    expect(setCookie).not.toContain("Secure");
    expect(setCookieOf(callback.headers.getSetCookie(), "ft_oidc")).toContain("Max-Age=0");

    const dashboard = await appFetch("/dashboard", {
      headers: { Cookie: cookieOf(callback.headers.getSetCookie(), "ft_session") },
    });

    expect(dashboard.status).toBe(200);
    expect(await dashboard.text()).toContain("Makarra");

    const profile = await env.DB.prepare(
      "SELECT p.display_name, p.weekly_strength_target FROM auth_identities i" +
        " JOIN profiles p ON p.user_id = i.user_id WHERE i.subject = ?1",
    )
      .bind("flow-user")
      .first();

    expect(profile).toEqual({ display_name: "athlet", weekly_strength_target: 3 });
  });
});

describe("oidc login rejection", () => {
  it("rejects an ID token signed with a key outside the provider JWKS", async () => {
    const { callback } = await driveLogin({
      subject: "forged-user",
      email: "forged@example.com",
      signingKey: "foreign",
    });

    expect(callback.headers.get("location")).toBe("/login?error=provider");
    expect(callback.headers.getSetCookie().some((value) => value.startsWith("ft_session="))).toBe(
      false,
    );
    expect(
      await rowCount("SELECT count(*) AS n FROM auth_identities WHERE subject = ?1", "forged-user"),
    ).toBe(0);
  });

  it("serves /login with the provider and rejects an unknown provider", async () => {
    const login = await appFetch("/login");
    expect(login.status).toBe(200);
    expect(await login.text()).toContain("/auth/oidc/test/start");

    const response = await appFetch("/auth/oidc/nope/start");
    expect(response.status).toBe(404);

    const callback = await appFetch("/auth/oidc/nope/callback?state=s&code=c");
    expect(callback.headers.get("location")).toBe("/login?error=invalid_callback");
  });
});

describe("verified email gate", () => {
  it("rejects an unverified email without creating an account", async () => {
    const { callback } = await driveLogin({
      subject: "unverified-user",
      email: "unverified@example.com",
      emailVerified: false,
    });

    expect(callback.headers.get("location")).toBe("/login?error=email_not_verified");
    expect(callback.headers.getSetCookie().some((value) => value.startsWith("ft_session="))).toBe(
      false,
    );
    expect(
      await rowCount(
        "SELECT count(*) AS n FROM auth_identities WHERE subject = ?1",
        "unverified-user",
      ),
    ).toBe(0);
    expect(
      await rowCount("SELECT count(*) AS n FROM users WHERE email = ?1", "unverified@example.com"),
    ).toBe(0);
  });

  it("logs a known identity in even when the email is no longer verified", async () => {
    const identity = { subject: "known-user", email: "known@example.com" };
    await driveLogin(identity);

    const { callback } = await driveLogin({ ...identity, emailVerified: false });
    expect(callback.headers.get("location")).toBe("/dashboard");
    expect(
      await rowCount("SELECT count(*) AS n FROM users WHERE email = ?1", "known@example.com"),
    ).toBe(1);
  });
});

describe("login transaction binding", () => {
  it("rejects a replayed callback state", async () => {
    const { callback, callbackUrl, cookie } = await driveLogin({
      subject: "replay-user",
      email: "replay@example.com",
    });

    expect(callback.headers.get("location")).toBe("/dashboard");

    const replay = await appFetch(callbackUrl, { headers: { Cookie: cookie } });
    expect(replay.status).toBe(302);
    expect(replay.headers.get("location")).toBe("/login?error=expired");
  });

  it("rejects a callback whose ft_oidc cookie is missing", async () => {
    const callbackUrl = await driveAuthorize();

    const callback = await appFetch(callbackUrl);
    expect(callback.status).toBe(302);
    expect(callback.headers.get("location")).toBe("/login?error=state");
  });
});

describe("logout", () => {
  it("invalidates the session", async () => {
    const { callback } = await driveLogin({ subject: "logout-user", email: "logout@example.com" });
    const session = cookieOf(callback.headers.getSetCookie(), "ft_session");

    const before = await appFetch("/dashboard", { headers: { Cookie: session } });
    expect(before.status).toBe(200);

    const logout = await appFetch("/logout", { method: "POST", headers: { Cookie: session } });
    expect(logout.status).toBe(302);
    expect(logout.headers.get("location")).toBe("/login");
    expect(setCookieOf(logout.headers.getSetCookie(), "ft_session")).toContain("Max-Age=0");

    const after = await appFetch("/dashboard", { headers: { Cookie: session } });
    expect(after.status).toBe(302);
    expect(after.headers.get("location")).toBe("/login");
  });
});

describe("api token auth", () => {
  it("authenticates /api/tokens with a created token and mints one over the API", async () => {
    const session = await loginSessionCookie({
      subject: "token-user",
      email: "tokens@example.com",
    });

    // The dashboard issues stk_ keys in Talos (#81); the id is the Talos key id.
    const token = await createBrowserToken(session, "Coach Bot");
    expect(token).toMatch(/^stk_v1_/u);

    const listed = await appFetch("/api/tokens", { headers: { Authorization: "Bearer " + token } });
    expect(listed.status).toBe(200);
    const list = TokenListSchema.parse(await listed.json());
    expect(list.tokens.map((entry) => entry.name)).toEqual(["Coach Bot"]);
    expect(list.tokens.map((entry) => entry.id)[0]).toMatch(/^[0-9a-f-]{36}$/u);

    const apiCreate = await appFetch("/api/tokens", {
      method: "POST",
      headers: { Authorization: "Bearer " + token, "content-type": "application/json" },
      body: JSON.stringify({ name: "Second Bot" }),
    });

    expect(apiCreate.status).toBe(201);
    const created = TokenCreatedSchema.parse(await apiCreate.json());
    // New keys come from Talos (#81); browser-made ft_ tokens above keep working.
    expect(created.token).toMatch(/^stk_v1_/u);
    expect(created.revoked_at).toBeNull();
  });
});

describe("api token revocation", () => {
  it("gives a revoked token the same 401 as an unknown or missing one", async () => {
    const session = await loginSessionCookie({
      subject: "revoke-user",
      email: "revoke@example.com",
    });

    const token = await createBrowserToken(session, "Revoke Bot");

    const apiCreate = await appFetch("/api/tokens", {
      method: "POST",
      headers: { Authorization: "Bearer " + token, "content-type": "application/json" },
      body: JSON.stringify({ name: "Short Lived" }),
    });

    const created = TokenCreatedSchema.parse(await apiCreate.json());

    const revoked = await appFetch("/api/tokens/" + created.id, {
      method: "DELETE",
      headers: { Authorization: "Bearer " + created.token },
    });

    expect(revoked.status).toBe(200);

    const afterRevoke = await appFetch("/api/tokens", {
      headers: { Authorization: "Bearer " + created.token },
    });

    expect(afterRevoke.status).toBe(401);

    const unknown = await appFetch("/api/tokens", {
      headers: { Authorization: "Bearer ft_" + "a".repeat(43) },
    });

    expect(unknown.status).toBe(401);
    expect(await afterRevoke.json()).toEqual(await unknown.json());

    const anonymous = await appFetch("/api/tokens");
    expect(anonymous.status).toBe(401);
  });
});

describe("api token isolation", () => {
  it("keeps the second user away from the first user's tokens", async () => {
    const sessionA = await loginSessionCookie({ subject: "iso-a", email: "iso-a@example.com" });
    const sessionB = await loginSessionCookie({ subject: "iso-b", email: "iso-b@example.com" });

    const tokenA = await createBrowserToken(sessionA, "Iso Bot A");
    const tokenB = await createBrowserToken(sessionB, "Iso Bot B");

    const responseB = await appFetch("/api/tokens", {
      headers: { Authorization: "Bearer " + tokenB },
    });

    const listB = TokenListSchema.parse(await responseB.json());
    expect(listB.tokens.map((entry) => entry.name)).toEqual(["Iso Bot B"]);

    const responseA = await appFetch("/api/tokens", {
      headers: { Authorization: "Bearer " + tokenA },
    });

    const listA = TokenListSchema.parse(await responseA.json());
    expect(listA.tokens.map((entry) => entry.name)).toEqual(["Iso Bot A"]);

    // B cannot revoke A's token: 404, and A's token keeps working.
    const idOfA = z.string().parse(listA.tokens.map((entry) => entry.id)[0]);

    const foreignDelete = await appFetch("/api/tokens/" + idOfA, {
      method: "DELETE",
      headers: { Authorization: "Bearer " + tokenB },
    });

    expect(foreignDelete.status).toBe(404);

    const stillValid = await appFetch("/api/tokens", {
      headers: { Authorization: "Bearer " + tokenA },
    });

    expect(stillValid.status).toBe(200);
  });
});
