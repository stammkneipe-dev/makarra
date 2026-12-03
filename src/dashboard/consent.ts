import { escapeHtml } from "../http";
import { SITE_CSS } from "./styles";

/** The facts the MCP authorization spec requires on a consent page, already resolved. */
export interface ConsentView {
  readonly clientName: string;
  readonly redirectHost: string;
  readonly redirectIsLoopback: boolean;
  readonly handle: string;
  readonly csrf: string;
}

const CONSENT_CSS =
  "main{max-width:34em;padding-top:24px;padding-bottom:40px}" +
  ".actions{display:flex;gap:12px;flex-wrap:wrap;margin-top:20px}" +
  "button{font:inherit;font-weight:600;padding:12px 20px;border-radius:12px;cursor:pointer}" +
  ".allow{background:var(--fill);color:#fff;border:0}" +
  ".deny{background:var(--surface);color:var(--ink);border:1px solid var(--line)}" +
  "button:focus-visible{outline:3px solid var(--kraft);outline-offset:3px}";

/** A German page in the landing page's paper look, kept out of search engines. */
export function oauthPage(title: string, body: string): string {
  return [
    "<!doctype html>",
    '<html lang="de"><head><meta charset="utf-8">',
    '<meta name="viewport" content="width=device-width, initial-scale=1">',
    '<meta name="robots" content="noindex,nofollow">',
    `<title>${escapeHtml(title)}</title>`,
    `<style>${SITE_CSS}${CONSENT_CSS}</style></head>`,
    `<body><main class="wrap">${body}</main></body></html>`,
  ].join("");
}

function loopbackWarning(view: ConsentView): string {
  if (!view.redirectIsLoopback) return "";

  return (
    '<p class="note"><strong>Der Zugang geht an ein Programm auf deinem Rechner.</strong> ' +
    "Erlaube ihn nur, wenn du die Verbindung gerade selbst gestartet hast.</p>"
  );
}

/** Every client-supplied string is escaped: names come from dynamic registration. */
export function consentPage(view: ConsentView): string {
  const name = escapeHtml(view.clientName);

  return oauthPage(
    "Zugriff erlauben",
    `<h1>${name} mit Makarra verbinden?</h1>` +
      `<p class="lead">${name} möchte auf dein Makarra-Konto zugreifen.</p>` +
      "<p>Lesen und Schreiben: Trainings, Pläne, Vorlagen, Gewicht.</p>" +
      `<p>Der Zugang geht an <strong>${escapeHtml(view.redirectHost)}</strong>. ` +
      "Der Name der App ist nicht geprüft.</p>" +
      loopbackWarning(view) +
      '<p class="note">Du kannst den Zugang jederzeit im Dashboard widerrufen.</p>' +
      '<form method="post" action="/oauth/authorize">' +
      `<input type="hidden" name="handle" value="${escapeHtml(view.handle)}">` +
      `<input type="hidden" name="csrf" value="${escapeHtml(view.csrf)}">` +
      '<div class="actions">' +
      '<button class="allow" type="submit" name="decision" value="allow">Erlauben</button>' +
      '<button class="deny" type="submit" name="decision" value="deny">Ablehnen</button>' +
      "</div></form>",
  );
}

export function oauthErrorPage(message: string): string {
  return oauthPage(
    "Verbindung fehlgeschlagen",
    "<h1>Verbindung fehlgeschlagen</h1>" +
      `<p class="lead">${escapeHtml(message)}</p>` +
      '<p><a href="/dashboard">Zum Dashboard</a></p>',
  );
}
