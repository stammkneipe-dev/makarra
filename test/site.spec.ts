import { describe, expect, it } from "vitest";
import { z } from "zod";

import { appFetch, loginSessionCookie } from "./auth-flow";

const TESTFLIGHT = "https://testflight.apple.com/join/Rd5jsHt7";

const AppLdSchema = z.object({
  "@type": z.literal("MobileApplication"),
  name: z.literal("Makarra"),
  operatingSystem: z.literal("iOS"),
  inLanguage: z.literal("de"),
  downloadUrl: z.string(),
  offers: z.object({ price: z.literal("0"), priceCurrency: z.literal("EUR") }),
});

function jsonLd(html: string): z.infer<typeof AppLdSchema> {
  const match = html.match(/<script type="application\/ld\+json">(.*?)<\/script>/su);
  const parsed: unknown = JSON.parse(match?.[1] ?? "null");

  return AppLdSchema.parse(parsed);
}

describe("public landing page", () => {
  it("answers 200 without a cookie, with download link and meta", async () => {
    const response = await appFetch("/");
    expect(response.status).toBe(200);
    expect(response.headers.get("cache-control")).toBe("public, max-age=3600");

    const html = await response.text();
    expect(html).toContain('<html lang="de">');
    expect(html).toContain(`href="${TESTFLIGHT}"`);
    expect(html).toContain("Kostenlos testen (TestFlight)");
    expect(html).toMatch(/<title>Makarra – kostenlose Trainings-App[^<]*<\/title>/u);
    expect(html).toContain('<meta name="description" content="');
    expect(html).toContain('<link rel="canonical" href="https://makarra.stammkneipe.dev/">');
    expect(html).toContain('property="og:image" content="https://makarra.stammkneipe.dev/og.jpg"');
    expect(html).toContain('name="twitter:card" content="summary_large_image"');
    expect(html).toContain('name="apple-itunes-app" content="app-id=6841664338"');
    expect(html).not.toContain("noindex");
    expect(html).not.toContain('href="/dashboard"');
    expect(jsonLd(html).downloadUrl).toBe(TESTFLIGHT);
  });

  it("states the shared account, the sign-in providers and the Google data use", async () => {
    const html = await (await appFetch("/")).text();

    for (const name of [
      "stammkneipe.dev",
      "Makarra",
      "Alderra",
      "Fennra",
      "Ory",
      "auth.stammkneipe.dev",
    ])
      expect(html).toContain(name);
    expect(html).toContain('href="https://privacy.stammkneipe.dev/konto/"');
    expect(html).toContain("does not generate images with AI");
    expect(html).not.toContain("KI-Agent");
    expect(html).not.toContain("Anmeldung per Code");
  });

  it("shows a dashboard link to a signed-in visitor and keeps it out of shared caches", async () => {
    const session = await loginSessionCookie({ subject: "landing-user", email: "l@example.com" });
    const response = await appFetch("/", { headers: { Cookie: session } });

    expect(response.status).toBe(200);
    expect(response.headers.get("cache-control")).toBe("private, no-cache");
    expect(await response.text()).toContain('<a href="/dashboard">Zum Dashboard</a>');
  });
});

describe("dashboard", () => {
  it("redirects to /login without a session", async () => {
    const response = await appFetch("/dashboard");
    expect(response.status).toBe(302);
    expect(response.headers.get("location")).toBe("/login");
  });

  it("is noindex and no-store with a session", async () => {
    const session = await loginSessionCookie({ subject: "dash-meta", email: "d@example.com" });
    const response = await appFetch("/dashboard", { headers: { Cookie: session } });

    expect(response.status).toBe(200);
    expect(response.headers.get("cache-control")).toBe("no-store");
    expect(await response.text()).toContain('<meta name="robots" content="noindex,nofollow">');
  });

  it("keeps /login out of the index", async () => {
    expect(await (await appFetch("/login")).text()).toContain("noindex,nofollow");
  });
});

describe("crawler files", () => {
  it("serves robots.txt with the disallowed paths and the sitemap", async () => {
    const response = await appFetch("/robots.txt");
    expect(response.status).toBe(200);
    expect(response.headers.get("content-type")).toContain("text/plain");
    expect(await response.text()).toBe(
      [
        "User-agent: *",
        "Disallow: /login",
        "Disallow: /auth/",
        "Disallow: /tokens",
        "Disallow: /dashboard",
        "Disallow: /share/",
        "Disallow: /api/",
        "",
        "Sitemap: https://makarra.stammkneipe.dev/sitemap.xml",
        "",
      ].join("\n"),
    );
  });

  it("lists only public pages on this host in sitemap.xml", async () => {
    const response = await appFetch("/sitemap.xml");
    expect(response.status).toBe(200);
    expect(response.headers.get("content-type")).toContain("application/xml");

    expect((await response.text()).match(/<loc>[^<]+<\/loc>/gu)).toEqual([
      "<loc>https://makarra.stammkneipe.dev/</loc>",
      "<loc>https://makarra.stammkneipe.dev/impressum</loc>",
      "<loc>https://makarra.stammkneipe.dev/mcp-setup</loc>",
    ]);
  });
});

describe("legal pages", () => {
  it("serves the Impressum publicly with name and contact", async () => {
    const response = await appFetch("/impressum");
    expect(response.status).toBe(200);
    expect(response.headers.get("cache-control")).toBe("public, max-age=3600");

    const html = await response.text();
    expect(html).toContain("Henry Sachs");
    expect(html).toContain("mailto:support@stammkneipe.dev");
    expect(html).toContain(
      '<link rel="canonical" href="https://makarra.stammkneipe.dev/impressum">',
    );
  });

  it("redirects /datenschutz and /support to the maintained pages", async () => {
    const privacy = await appFetch("/datenschutz");
    expect(privacy.status).toBe(301);
    expect(privacy.headers.get("location")).toBe("https://privacy.stammkneipe.dev/makarra/");

    const support = await appFetch("/support");
    expect(support.status).toBe(301);
    expect(support.headers.get("location")).toBe(
      "https://privacy.stammkneipe.dev/makarra/support/",
    );
  });
});
