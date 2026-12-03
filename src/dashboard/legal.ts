import { siteFooter, siteHeader } from "./chrome";
import type { Visitor } from "./chrome";
import { publicPage } from "./head";
import { SITE_ORIGIN, SITEMAP_PATHS, SUPPORT_EMAIL } from "./site";

export function impressumPage(visitor: Visitor): string {
  const body =
    siteHeader(visitor) +
    '<main class="wrap legal"><h1>Impressum</h1>' +
    "<h2>Angaben gemäß § 5 DDG</h2>" +
    "<p>Henry Sachs<br>" +
    // Blocks release: § 5 DDG requires a postal address. Henry replaces the placeholder line.
    "<!-- ANSCHRIFT: Straße Hausnummer<br>PLZ Ort -->" +
    "Anschrift folgt</p>" +
    `<p>E-Mail: <a href="mailto:${SUPPORT_EMAIL}">${SUPPORT_EMAIL}</a></p>` +
    "<h2>Verantwortlich für den Inhalt</h2><p>Henry Sachs, Anschrift wie oben.</p>" +
    "</main>" +
    siteFooter();

  return publicPage(
    {
      path: "/impressum",
      title: "Impressum – Makarra",
      description: "Impressum der Trainings-App Makarra: Anbieter und Kontakt.",
      extraHead: "",
    },
    body,
  );
}

export function robotsTxt(): string {
  return [
    "User-agent: *",
    "Disallow: /login",
    "Disallow: /auth/",
    "Disallow: /tokens",
    "Disallow: /dashboard",
    "Disallow: /share/",
    "Disallow: /api/",
    "",
    `Sitemap: ${SITE_ORIGIN}/sitemap.xml`,
    "",
  ].join("\n");
}

export function sitemapXml(): string {
  const urls = SITEMAP_PATHS.map((path) => `<url><loc>${SITE_ORIGIN}${path}</loc></url>`).join("");

  return (
    '<?xml version="1.0" encoding="UTF-8"?>\n' +
    `<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">${urls}</urlset>\n`
  );
}
