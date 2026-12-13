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
    `<button class="danger" type="submit" aria-label="${escapeHtml(token.name)} widerrufen">Token widerrufen</button>` +
    "</form>"
  );
}

function tokenItem(token: Readonly<ApiTokenInfo>, now: number): string {
  const used = token.last_used_at === null ? "nie benutzt" : "zuletzt " + day(token.last_used_at);

  return (
    '<li class="token-row"><div><div class="token-name">' +
    `<strong>${escapeHtml(token.name)}</strong><span class="badge">${token.kind === "legacy" ? "ft_ · Legacy" : "stk_v1_ · Talos"}</span></div>` +
    `<p class="token-meta">Angelegt ${day(token.created_at)} · ${used}</p>` +
    `<p class="token-note">${tokenNote(token, now)}</p></div>${revokeForm(token)}</li>`
  );
}

/** The user's API keys: Talos keys and older ft_ tokens in one list, newest first. */
export function tokenSection(
  tokens: readonly Readonly<ApiTokenInfo>[],
  partial: boolean,
  now: number,
): string {
  const form =
    '<div class="panel"><h2>Neuen Token erstellen</h2>' +
    '<p class="note">Ein eigener Token pro Bot oder Client. Neue Tokens beginnen mit <code>stk_v1_</code>. Das Ablaufdatum siehst du nach dem Erstellen.</p>' +
    '<form method="post" action="/tokens">' +
    '<label for="token-name">Token-Name<input id="token-name" name="name" required maxlength="80" value="Coach-Bot" aria-describedby="token-name-hint"></label>' +
    '<p id="token-name-hint" class="note">Wähle einen Namen, den du später wiedererkennst, etwa „Coach-Bot“.</p>' +
    '<button class="primary" type="submit">Token erstellen</button></form></div>';

  const outage = partial
    ? '<p role="status">Der Anmeldedienst ist gerade nicht erreichbar. Die neuen Schlüssel ' +
      "fehlen in der Liste. Das Erstellen ist vorübergehend nicht möglich. Versuche es später erneut.</p>"
    : "";

  const items = tokens.map((token) => tokenItem(token, now));

  const list =
    items.length === 0
      ? '<p class="empty">Noch keine Tokens. Erstelle deinen ersten Token, um einen Bot zu verbinden.</p>'
      : '<ul class="token-list">' + items.join("") + "</ul>";

  return (
    form +
    '<div class="panel"><div class="section-heading"><h2>Deine Tokens</h2><span class="badge">' +
    tokens.length +
    "</span></div>" +
    outage +
    list +
    "</div>"
  );
}
