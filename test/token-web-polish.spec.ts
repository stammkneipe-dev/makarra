import { describe, expect, it } from "vitest";
import { dashboardPage } from "../src/dashboard/dashboard";
import { newTokenPage } from "../src/dashboard/new-token";
import { appFetch, loginSessionCookie } from "./auth-flow";

describe("token presentation", () => {
  it("provides a real token anchor and escapes token names and revoke labels", () => {
    const html = dashboardPage([], {
      partial: false,
      now: Date.now(),
      tokens: [
        {
          id: "old/id",
          name: '<img src=x onerror="bad">',
          kind: "legacy",
          created_at: "2026-12-01T00:00:00Z",
          last_used_at: null,
          revoked_at: null,
          expires_at: null,
        },
      ],
    });

    expect(html).toContain('id="api-tokens"');
    expect(html).toContain('action="/tokens/old%2Fid/revoke"');
    expect(html).toContain("&lt;img src=x onerror=&quot;bad&quot;&gt;");
    expect(html).not.toContain("<img src=x");
    expect(html).toContain('name="robots" content="noindex,nofollow"');
    expect(html).toContain('href="/mcp-setup"');
  });

  it("keeps the one-time value escaped with manual and progressive save controls", () => {
    const html = newTokenPage("DEMO</textarea><script>bad</script>", "2027-01-02T00:00:00Z");

    expect(html).toContain("DEMO&lt;/textarea&gt;&lt;script&gt;bad&lt;/script&gt;");
    expect(html).toContain('for="token-secret"');
    expect(html).toContain('id="token-secret"');
    expect(html).toContain("Token kopieren");
    expect(html).toContain("Als Datei speichern");
    expect(html).toContain("manuell kopieren");
    expect(html).toContain("Gültig bis 2027-01-02");
    expect(html).not.toContain("localStorage");
    expect(html).not.toContain("fetch(");
  });
});

describe("private token routes", () => {
  it("keeps dashboard and issuance private and no-store", async () => {
    const session = await loginSessionCookie({
      subject: "polish-private",
      email: "polish@example.com",
    });

    const dashboard = await appFetch("/dashboard", { headers: { Cookie: session } });

    const issued = await appFetch("/tokens", {
      method: "POST",
      headers: { Cookie: session, "content-type": "application/x-www-form-urlencoded" },
      body: "name=Polish",
    });

    expect(dashboard.headers.get("cache-control")).toBe("no-store");
    expect(issued.status).toBe(200);
    expect(issued.headers.get("cache-control")).toBe("no-store");
    expect((await issued.text()).includes('id="copy-token"')).toBe(true);
    expect((await appFetch("/dashboard")).status).toBe(302);
  });
});

describe("public MCP setup", () => {
  it("is accessible without credentials and contains accurate, secret-free setup", async () => {
    const response = await appFetch("/mcp-setup");
    const html = await response.text();

    expect(response.status).toBe(200);
    expect(response.headers.get("cache-control")).toBe("public, max-age=3600");
    expect(html).toContain('<html lang="de">');
    expect(html.match(/<h1>/gu)).toHaveLength(1);
    expect(html).toContain('aria-label="Auf dieser Seite"');

    for (const id of ["verbindung", "zugriff", "plugins", "client", "hilfe"]) {
      expect(html).toContain(`href="#${id}"`);
      expect(html).toContain(`id="${id}"`);
    }

    expect(html).toContain("https://makarra.stammkneipe.dev/mcp");
    expect(html).toContain("Streamable HTTP");
    expect(html).toContain("Bearer ${MAKARRA_API_TOKEN}");
    expect(html).toContain("~/.copilot/mcp-config.json");
    expect(html).toContain("/plugin marketplace add stammkneipe-dev/makarra");
    expect(html).toContain("/plugin install makarra@stammkneipe-dev");
    expect(html).toContain("Benutzerdefinierten Konnektor hinzufügen");
    expect(html).toContain("Add custom MCP server");
    expect(html).toContain(
      "opencode mcp add makarra --global --url https://makarra.stammkneipe.dev/mcp",
    );
    expect(html).toContain("codex mcp add makarra --url https://makarra.stammkneipe.dev/mcp");
    expect(html).toContain(
      "grok mcp add --transport http makarra https://makarra.stammkneipe.dev/mcp",
    );
    expect(html).toContain("/add-plugin https://github.com/stammkneipe-dev/makarra");
    expect(html).toContain('href="/dashboard#api-tokens">Zur Token-Verwaltung</a>');
    expect(html).toContain('href="/dashboard#api-tokens">Token-Verwaltung</a>');
    expect(html).toContain("Ory-Login-Token gehört nicht");
    expect(html).toContain("401:");
    expect(html).toContain("403:");
    expect(html).not.toContain('name="name"');
    expect(html).not.toContain("ft_session");
    expect(html).not.toContain("<form");
  });

  it("links the guide from the landing page and includes it in the sitemap", async () => {
    expect(await (await appFetch("/")).text()).toContain('href="/mcp-setup"');
    expect(await (await appFetch("/sitemap.xml")).text()).toContain(
      "https://makarra.stammkneipe.dev/mcp-setup",
    );
  });
});
