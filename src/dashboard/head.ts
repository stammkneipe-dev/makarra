import { escapeHtml } from "../http";
import { APP_STORE_ID, SITE_ORIGIN } from "./site";
import type { SiteVerification } from "./site";
import { SITE_CSS } from "./styles";

export interface PageMeta {
  /** Canonical path on this host. `null` for a page that is not an address, such as the 404. */
  readonly path: string | null;
  readonly title: string;
  readonly description: string;
  /** Extra tags for this page only, already HTML: JSON-LD, verification metas. */
  readonly extraHead: string;
}

function metaTag(attribute: "name" | "property", key: string, content: string): string {
  return `<meta ${attribute}="${key}" content="${escapeHtml(content)}">`;
}

function shareTags(meta: PageMeta, url: string): readonly string[] {
  const image = SITE_ORIGIN + "/og.jpg";

  return [
    metaTag("property", "og:type", "website"),
    metaTag("property", "og:site_name", "Makarra"),
    metaTag("property", "og:locale", "de_DE"),
    metaTag("property", "og:url", url),
    metaTag("property", "og:title", meta.title),
    metaTag("property", "og:description", meta.description),
    metaTag("property", "og:image", image),
    metaTag("property", "og:image:width", "1200"),
    metaTag("property", "og:image:height", "630"),
    metaTag("property", "og:image:alt", "Makarra, Trainingslog fürs Studio"),
    metaTag("name", "twitter:card", "summary_large_image"),
    metaTag("name", "twitter:title", meta.title),
    metaTag("name", "twitter:description", meta.description),
    metaTag("name", "twitter:image", image),
    metaTag("name", "twitter:image:alt", "Makarra, Trainingslog fürs Studio"),
  ];
}

function headTags(meta: PageMeta): readonly string[] {
  const url = meta.path === null ? null : SITE_ORIGIN + meta.path;

  return [
    '<meta charset="utf-8">',
    '<meta name="viewport" content="width=device-width, initial-scale=1">',
    `<title>${escapeHtml(meta.title)}</title>`,
    metaTag("name", "description", meta.description),
    metaTag("name", "robots", url === null ? "noindex" : "index,follow"),
    ...(url === null
      ? []
      : [`<link rel="canonical" href="${escapeHtml(url)}">`, ...shareTags(meta, url)]),
    metaTag("name", "apple-itunes-app", "app-id=" + APP_STORE_ID),
    '<meta name="theme-color" content="#F4EFE6" media="(prefers-color-scheme: light)">',
    '<meta name="theme-color" content="#121212" media="(prefers-color-scheme: dark)">',
    '<link rel="icon" href="/favicon.ico" sizes="32x32">',
    '<link rel="apple-touch-icon" href="/apple-touch-icon.png">',
    `<style>${SITE_CSS}</style>`,
    meta.extraHead,
  ];
}

/** A crawlable German page on the public site: full meta, inline CSS, no script. */
export function publicPage(meta: PageMeta, body: string): string {
  return [
    "<!doctype html>",
    '<html lang="de"><head>',
    ...headTags(meta),
    "</head><body>",
    body,
    "</body></html>",
  ].join("");
}

export function verificationTags(verifications: readonly SiteVerification[]): string {
  return verifications
    .map((verification) => metaTag("name", verification.name, verification.content))
    .join("");
}

/** JSON inside a script element; `<` is escaped so the payload cannot close the element. */
export function jsonLdScript(json: string): string {
  return `<script type="application/ld+json">${json.replaceAll("<", "\\u003c")}</script>`;
}
