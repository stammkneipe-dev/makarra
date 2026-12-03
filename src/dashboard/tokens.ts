import { escapeHtml } from "../http";
import type { ApiTokenInfo } from "../types";

/** A key this close to its expiry gets a warning; Talos keys live one year (#81). */
const EXPIRY_WARNING_MS = 30 * 86_400_000;

function day(iso: string): string {
  return escapeHtml(iso.slice(0, 10));
}

/** The line under a key's name: when it ends, or why it should be replaced. */
function tokenNote(token: Readonly<ApiTokenInfo>, now: number): string {
  if (token.revoked_at !== null) return "widerrufen am " + day(token.revoked_at);

  if (token.kind === "legacy") return "alter Token ohne Ablauf, bitte durch einen neuen ersetzen";

  if (token.expires_at === null) return "";

  const left = Date.parse(token.expires_at) - now;

  if (left <= 0) return '<strong role="alert">abgelaufen am ' + day(token.expires_at) + "</strong>";

  if (left <= EXPIRY_WARNING_MS)
    return (
      '<strong role="alert">läuft am ' +
      day(token.expires_at) +
      " ab, bitte rechtzeitig einen neuen anlegen</strong>"
    );

  return "gültig bis " + day(token.expires_at);
}

function revokeForm(token: Readonly<ApiTokenInfo>): string {
  if (token.revoked_at !== null) return "";

  return (
    `<form method="post" action="/tokens/${encodeURIComponent(token.id)}/revoke">` +
    `<button type="submit" aria-label="${escapeHtml(token.name)} widerrufen">Widerrufen</button>` +
    "</form>"
  );
}

function tokenItem(token: Readonly<ApiTokenInfo>, now: number): string {
  const used = token.last_used_at === null ? "nie benutzt" : "zuletzt " + day(token.last_used_at);

  return (
    `<li><strong>${escapeHtml(token.name)}</strong>, angelegt ${day(token.created_at)}, ${used}` +
    `<br>${tokenNote(token, now)} ${revokeForm(token)}</li>`
  );
}

/** The user's API keys: Talos keys and older ft_ tokens in one list, newest first. */
export function tokenSection(
  tokens: readonly Readonly<ApiTokenInfo>[],
  partial: boolean,
  now: number,
): string {
  const form =
    '<form method="post" action="/tokens">' +
    '<label>Name <input name="name" required maxlength="80" value="iPhone"></label> ' +
    '<button type="submit">Token anlegen</button></form>';

  const outage = partial
    ? '<p role="status">Der Anmeldedienst ist gerade nicht erreichbar. Die neuen Schlüssel ' +
      "fehlen in der Liste und lassen sich gleich wieder anlegen.</p>"
    : "";

  const items = tokens.map((token) => tokenItem(token, now));
  const list = items.length === 0 ? "<p>Noch keine Tokens.</p>" : "<ul>" + items.join("") + "</ul>";

  return "<h2>API-Token</h2>" + form + outage + list;
}
