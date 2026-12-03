import { describe, expect, it } from "vitest";
import { z } from "zod";

import { appFetch, cookieOf, loginSessionCookie } from "./auth-flow";
import { listTools, mcpPost } from "./mcp-flow";
import {
  authorizePath,
  grantIdOn,
  locationOf,
  loginCarrying,
  oauthAccessToken,
  openConsent,
  REDIRECT_URI,
  registerClient,
  submitConsent,
} from "./oauth-flow";
import { send, userToken } from "./training-flow";

describe("oauth metadata", () => {
  it("publishes authorization server metadata with registration and PKCE", async () => {
    const response = await appFetch("/.well-known/oauth-authorization-server");

    const metadata = z
      .object({
        issuer: z.string(),
        authorization_endpoint: z.string(),
        token_endpoint: z.string(),
        registration_endpoint: z.string(),
        code_challenge_methods_supported: z.array(z.string()),
      })
      .parse(await response.json());

    expect(metadata).toMatchObject({
      issuer: "http://localhost:8787",
      authorization_endpoint: "http://localhost:8787/oauth/authorize",
      token_endpoint: "http://localhost:8787/oauth/token",
      registration_endpoint: "http://localhost:8787/oauth/register",
      code_challenge_methods_supported: ["S256"],
    });
  });

  it("publishes protected resource metadata for /mcp", async () => {
    const response = await appFetch("/.well-known/oauth-protected-resource/mcp");

    expect(response.status).toBe(200);
    expect(await response.json()).toMatchObject({
      resource: "http://localhost:8787/mcp",
      authorization_servers: ["http://localhost:8787"],
    });
  });
});

describe("oauth registration and login", () => {
  it("registers a client dynamically", async () => {
    expect(await registerClient("Claude")).not.toBe("");
  });

  it("sends a browser without a session through the login and back", async () => {
    const path = await authorizePath(await registerClient("Grok"));
    const first = await appFetch(path);

    expect(first.status).toBe(302);
    expect(first.headers.get("location")).toBe("/auth/oidc/test/start");

    const pending = cookieOf(first.headers.getSetCookie(), "ft_oauth");
    const callback = await loginCarrying("oauth-return", pending);

    expect(callback.status).toBe(302);
    expect(callback.headers.get("location")).toBe(path);
  });
});

describe("oauth consent", () => {
  it("renders the German consent page, noindex and no-store", async () => {
    const session = await loginSessionCookie({ subject: "oauth-page", email: "p@example.com" });

    const page = await appFetch(await authorizePath(await registerClient("<b>Bot</b>")), {
      headers: { Cookie: session },
    });

    const html = await page.text();

    expect(page.status).toBe(200);
    expect(page.headers.get("cache-control")).toBe("no-store");
    expect(page.headers.get("x-frame-options")).toBe("DENY");
    expect(html).toContain('<meta name="robots" content="noindex,nofollow">');
    expect(html).toContain("&lt;b&gt;Bot&lt;/b&gt;");
    expect(html).toContain("<strong>agent.example</strong>");
    expect(html).toContain("Lesen und Schreiben: Trainings, Pläne, Vorlagen, Gewicht.");
  });

  it("refuses a consent post without the session's csrf token", async () => {
    const session = await loginSessionCookie({ subject: "oauth-csrf", email: "c@example.com" });
    const form = await openConsent(session, await authorizePath(await registerClient("Csrf")));
    const forged = await submitConsent(form, "allow", "0".repeat(64));

    expect(forged.status).toBe(400);
  });

  it("returns access_denied to the client on Ablehnen", async () => {
    const session = await loginSessionCookie({ subject: "oauth-deny", email: "n@example.com" });
    const form = await openConsent(session, await authorizePath(await registerClient("Deny")));
    const denied = await submitConsent(form, "deny");
    const location = locationOf(denied.headers.get("location"));

    expect(denied.status).toBe(302);
    expect(location.origin + location.pathname).toBe(REDIRECT_URI);
    expect(location.searchParams.get("error")).toBe("access_denied");
    expect(location.searchParams.get("state")).toBe("client-state");
  });
});

describe("oauth tokens", () => {
  it("lets an access token from the code flow list the MCP tools", async () => {
    const token = await oauthAccessToken("oauth-full");
    const { tools } = await listTools(token);

    expect(tools.map((tool) => tool.name)).toContain("list_sessions");
  });

  it("keeps /api/* on ft_ tokens only", async () => {
    const token = await oauthAccessToken("oauth-api");

    expect((await send(token, "GET", "/api/profile")).status).toBe(401);
    expect((await send(await userToken("oauth-api-ft"), "GET", "/api/profile")).status).toBe(200);
  });

  it("lists the grant on the dashboard and revokes it", async () => {
    const subject = "oauth-revoke";
    const token = await oauthAccessToken(subject);
    const session = await loginSessionCookie({ subject, email: subject + "@example.com" });
    const dashboard = await (await appFetch("/dashboard", { headers: { Cookie: session } })).text();
    const grantId = grantIdOn(dashboard);

    expect(dashboard).toContain("Agent oauth-revoke");
    expect(dashboard).toContain("https://makarra.stammkneipe.dev/mcp");

    const revoked = await appFetch("/oauth/grants/" + grantId + "/revoke", {
      method: "POST",
      headers: { Cookie: session },
    });

    expect(revoked.status).toBe(302);

    const after = await mcpPost(token, '{"jsonrpc":"2.0","id":1,"method":"tools/list"}');

    expect(after.status).toBe(401);
    expect(after.headers.get("www-authenticate")).toContain('error="invalid_token"');
  });
});
