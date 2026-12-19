import { Hono } from "hono";
import type { Context } from "hono";
import { sessionUser } from "../auth";
import type { Visitor } from "../dashboard/chrome";
import { landingPage } from "../dashboard/landing";
import { impressumPage, robotsTxt, sitemapXml } from "../dashboard/legal";
import { notFoundPage } from "../dashboard/not-found";
import { PRIVACY_URL, SUPPORT_URL } from "../dashboard/site";
import { mcpSetupPage } from "../dashboard/mcp-setup";
import { errorBody } from "../http";

/** Public documents: browsers and shared caches may keep them for an hour. */
export const PUBLIC_CACHE = "public, max-age=3600";

/** A signed-in visitor sees a dashboard link; that variant stays out of shared caches. */
const SIGNED_IN_CACHE = "private, no-cache";

async function visitorOf(db: Readonly<D1Database>, cookieHeader: string | null): Promise<Visitor> {
  const session = await sessionUser(db, cookieHeader);

  return session === undefined ? "anonymous" : "signed_in";
}

function publicResponse(body: string, contentType: string, cache: string): Response {
  return new Response(body, {
    headers: { "content-type": contentType, "cache-control": cache, vary: "Cookie" },
  });
}

function htmlFor(visitor: Visitor, html: string): Response {
  const cache = visitor === "signed_in" ? SIGNED_IN_CACHE : PUBLIC_CACHE;

  return publicResponse(html, "text/html; charset=utf-8", cache);
}

function permanentRedirect(location: string): Response {
  return new Response(null, {
    status: 301,
    headers: { location, "cache-control": PUBLIC_CACHE },
  });
}

/** The crawlable site: landing page, legal pages, robots.txt, sitemap.xml. No session required. */
export function siteRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/", async (c) => {
    const visitor = await visitorOf(c.env.DB, c.req.raw.headers.get("Cookie"));

    return htmlFor(visitor, landingPage(visitor));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/impressum", async (c) => {
    const visitor = await visitorOf(c.env.DB, c.req.raw.headers.get("Cookie"));

    return htmlFor(visitor, impressumPage(visitor));
  });

  app.get("/datenschutz", () => permanentRedirect(PRIVACY_URL));
  app.get("/support", () => permanentRedirect(SUPPORT_URL));
  app.get("/mcp-setup", () => htmlFor("anonymous", mcpSetupPage("anonymous")));
  app.get("/robots.txt", () =>
    publicResponse(robotsTxt(), "text/plain; charset=utf-8", PUBLIC_CACHE),
  );
  app.get("/sitemap.xml", () =>
    publicResponse(sitemapXml(), "application/xml; charset=utf-8", PUBLIC_CACHE),
  );

  return app;
}

/**
 * The last route: one canonical address per page (a trailing slash is a 301 to the path without
 * it), then a JSON 404 for the API and a German HTML 404 page for everything else.
 */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
export function siteFallback(c: Context<{ Bindings: Env }>): Response {
  const url = new URL(c.req.url);
  const isRead = c.req.method === "GET" || c.req.method === "HEAD";

  if (isRead && url.pathname !== "/" && url.pathname.endsWith("/"))
    return c.redirect(canonicalPath(url.pathname) + url.search, 301);

  if (url.pathname.startsWith("/api/"))
    return c.json(errorBody("not_found", "No such route."), 404);

  return c.html(notFoundPage(), 404);
}

/**
 * Same-origin path without the trailing slash. Leading slashes and backslashes collapse to one
 * slash, because a Location of `//host` or `/\host` sends the browser to another origin.
 */
function canonicalPath(pathname: string): string {
  const trimmed = pathname.replace(/\/+$/u, "").replace(/^[/\\]+/u, "");

  return `/${trimmed}`;
}
