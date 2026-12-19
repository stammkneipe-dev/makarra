import { describe, expect, it } from "vitest";
import { z } from "zod";

import { SITE_CSS } from "../src/dashboard/styles";
import { appFetch, loginSessionCookie } from "./auth-flow";

const APP_STORE = "https://apps.apple.com/de/app/makarra/id6841664338";

const AppLdSchema = z.object({
  "@type": z.literal("MobileApplication"),
  name: z.literal("Makarra"),
  operatingSystem: z.literal("iOS"),
  applicationCategory: z.literal("Health & Fitness"),
  inLanguage: z.literal("de"),
  screenshot: z.array(z.string()).min(3),
  author: z.object({
    "@type": z.literal("Person"),
    name: z.literal("Henry Sachs"),
    url: z.string(),
  }),
  downloadUrl: z.string(),
  offers: z.object({ price: z.literal("0"), priceCurrency: z.literal("EUR") }),
});

function jsonLd(html: string): z.infer<typeof AppLdSchema> {
  const match = html.match(/<script type="application\/ld\+json">(.*?)<\/script>/su);
  const parsed: unknown = JSON.parse(match?.[1] ?? "null");

  return AppLdSchema.parse(parsed);
}

describe("public landing page", () => {
  it("answers 200 without a cookie, with App Store badge and no TestFlight", async () => {
    const response = await appFetch("/");
    expect(response.status).toBe(200);
    expect(response.headers.get("cache-control")).toBe("public, max-age=3600");

    const html = await response.text();
    expect(html).toContain('<html lang="de">');
    expect(html).toContain("https://apps.apple.com/de/app/makarra/id6841664338");
    expect(html).toContain("Laden im App Store");
    expect(html).toContain('src="/img/app-store-badge-de.svg"');
    expect(html).not.toContain("testflight.apple.com");
    expect(html).not.toContain("noindex");
    expect(html).not.toContain('href="/dashboard"');
    expect(jsonLd(html).downloadUrl).toBe(APP_STORE);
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

describe("landing page extras", () => {
  it("carries the landing meta and structured app data", async () => {
    const html = await (await appFetch("/")).text();
    expect(html).toMatch(/<title>Makarra: kostenlose Trainings-App[^<]*<\/title>/u);
    expect(html).toContain('<meta name="description" content="');
    expect(html).toContain('<link rel="canonical" href="https://makarra.stammkneipe.dev/">');
    expect(html).toContain('property="og:image" content="https://makarra.stammkneipe.dev/og.jpg"');
    expect(html).toContain('name="twitter:card" content="summary_large_image"');
    expect(html).toContain('name="twitter:image:alt" content="Makarra, Trainingslog fürs Studio"');
    expect(html).toContain('<meta name="robots" content="index,follow">');
    expect(html).toContain('name="apple-itunes-app" content="app-id=6841664338"');
    expect(jsonLd(html).applicationCategory).toBe("Health & Fitness");
  });

  it("announces Android via the Play closed test, Obtainium and GitHub", async () => {
    const html = await (await appFetch("/")).text();

    const group = html.indexOf('href="https://groups.google.com/g/makarra-testers"');

    const optIn = html.indexOf(
      'href="https://play.google.com/apps/testing/dev.stammkneipe.makarra"',
    );

    expect(group).toBeGreaterThan(-1);
    expect(optIn).toBeGreaterThan(group);
    expect(
      html.indexOf('href="https://play.google.com/store/apps/details?id=dev.stammkneipe.makarra"'),
    ).toBeGreaterThan(optIn);
    expect(html).toContain("Obtainium");
    expect(html).toContain("https://github.com/stammkneipe-dev/makarra/releases/latest");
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

describe("public site hardening", () => {
  it("redirects plain HTTP to HTTPS with a permanent redirect", async () => {
    const response = await appFetch("http://makarra.stammkneipe.dev/impressum?x=1");

    expect(response.status).toBe(301);
    expect(response.headers.get("location")).toBe("https://makarra.stammkneipe.dev/impressum?x=1");
  });

  it("sends HSTS and hardening headers", async () => {
    const response = await appFetch("/");

    expect(response.headers.get("strict-transport-security")).toBe("max-age=31536000");
    expect(response.headers.get("x-content-type-options")).toBe("nosniff");
    expect(response.headers.get("referrer-policy")).toBe("strict-origin-when-cross-origin");
  });

  it("answers an unknown path with a German HTML 404 that is not indexed", async () => {
    const response = await appFetch("/foo");

    expect(response.status).toBe(404);

    const html = await response.text();
    expect(html).toContain('<html lang="de">');
    expect(html).toContain('<a href="/">Zur Startseite</a>');
    expect(html).toContain('<meta name="robots" content="noindex">');
    expect(html).not.toContain('rel="canonical"');
  });

  it("redirects a trailing slash to the canonical path", async () => {
    const response = await appFetch("/impressum/");

    expect(response.status).toBe(301);
    expect(response.headers.get("location")).toBe("/impressum");
  });

  it.each(["//evil.example/", "/%5Cevil.example/", "///evil.example/", "///"])(
    "keeps the trailing-slash redirect for %s on this origin",
    async (path) => {
      const response = await appFetch(path);
      const location = String(response.headers.get("location"));

      expect(response.status).toBe(301);
      expect(location).toMatch(/^\/[^/\\]*/u);
      expect(location.slice(1, 2)).not.toMatch(/[/\\]/u);
      expect(new URL(location, "https://makarra.stammkneipe.dev").host).toBe(
        "makarra.stammkneipe.dev",
      );
    },
  );
});

function cssToken(block: string, name: string): string {
  const match = block.match(new RegExp(`--${name}:(#[0-9A-Fa-f]{6})`, "u"));
  const value = match?.[1];

  if (value === undefined) throw new Error(`missing --${name}`);

  return value;
}

function linear(value: number): number {
  return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
}

function luminance(hex: string): number {
  const channel = (index: number): number =>
    linear(parseInt(hex.slice(index, index + 2), 16) / 255);

  return 0.2126 * channel(1) + 0.7152 * channel(3) + 0.0722 * channel(5);
}

function contrast(first: string, second: string): number {
  const a = luminance(first);
  const b = luminance(second);

  return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
}

describe("footer link contrast", () => {
  const light = SITE_CSS.slice(0, SITE_CSS.indexOf("@media"));
  const dark = SITE_CSS.slice(SITE_CSS.indexOf("@media"));

  it("keeps --kraft at 4.5:1 on the paper background in light and dark", () => {
    expect(contrast(cssToken(light, "kraft"), cssToken(light, "paper"))).toBeGreaterThanOrEqual(
      4.5,
    );
    expect(contrast(cssToken(dark, "kraft"), cssToken(dark, "paper"))).toBeGreaterThanOrEqual(4.5);
  });
});
