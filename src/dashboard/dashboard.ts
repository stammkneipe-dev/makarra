import { escapeHtml } from "../http";
import type { ApiTokenInfo } from "../types";
import { SITE_ORIGIN } from "./site";
import { tokenSection } from "./tokens";
import { accountPage } from "./account";

/** One OAuth connection of the user, as the dashboard lists it. */
export interface GrantView {
  readonly id: string;
  readonly clientName: string;
  readonly createdOn: string;
}

const MCP_URL = SITE_ORIGIN + "/mcp";

function mcpSection(): string {
  return (
    '<div class="panel"><p class="eyebrow">Coach verbinden</p><h2>KI-Agenten mit MCP</h2>' +
    '<p class="note">Lass deinen Agenten Trainingsdaten lesen und Trainingspläne schreiben.</p>' +
    `<p class="endpoint"><code>${MCP_URL}</code></p>` +
    '<p class="note">Streamable HTTP. Nutze OAuth, wenn dein Client es unterstützt, oder einen API-Token als Bearer-Header.</p>' +
    '<a class="action" href="/mcp-setup">MCP einrichten</a></div>'
  );
}

function grantList(grants: readonly GrantView[]): string {
  if (grants.length === 0) return "<p>Keine verbundenen Apps.</p>";

  const items = grants.map(
    (grant) =>
      `<li class="token-row"><div><strong>${escapeHtml(grant.clientName)}</strong><p class="token-meta">Verbunden seit ${escapeHtml(grant.createdOn)}</p></div>` +
      `<form method="post" action="/oauth/grants/${encodeURIComponent(grant.id)}/revoke">` +
      `<button class="danger" type="submit" aria-label="${escapeHtml(grant.clientName)} trennen">App trennen</button></form></li>`,
  );

  return '<ul class="token-list">' + items.join("") + "</ul>";
}

/** The user's API keys as the dashboard lists them; `partial` while the gate is down. */
export interface TokenView {
  readonly tokens: readonly Readonly<ApiTokenInfo>[];
  readonly partial: boolean;
  readonly now: number;
}

/** The signed-in token page. Shows no training data. */
export function dashboardPage(grants: readonly GrantView[], tokens: TokenView): string {
  const active = tokens.tokens.filter(
    (token) =>
      token.revoked_at === null &&
      (token.expires_at === null || Date.parse(token.expires_at) > tokens.now),
  ).length;

  return accountPage(
    "Tokens und Verbindungen – Makarra",
    '<div class="page-intro"><p class="eyebrow">Dein Makarra</p><h1>Tokens &amp; Verbindungen</h1>' +
      '<p class="lead">Verbinde deinen Coach mit Makarra. Erstelle API-Tokens und behalte den Zugriff deiner Apps im Blick.</p></div>' +
      '<dl class="metrics"><div class="metric"><dt>Aktive Tokens' +
      (tokens.partial ? " · sichtbar" : "") +
      "</dt><dd>" +
      active +
      "</dd></div>" +
      '<div class="metric"><dt>Verbundene Apps</dt><dd>' +
      grants.length +
      "</dd></div>" +
      '<div class="metric"><dt>Neue Tokens</dt><dd>Talos</dd></div></dl>' +
      '<div class="account-layout"><div id="api-tokens">' +
      tokenSection(tokens.tokens, tokens.partial, tokens.now) +
      '</div><aside aria-label="Verbindungen und Hilfe">' +
      '<div class="panel"><h2>Training begleiten</h2><a class="action" href="/trainer">Trainer</a> · <a href="/trainer#freigaben">Freigaben</a> · <a href="/import">Training importieren</a></div>' +
      mcpSection() +
      '<div class="panel"><h2>Verbundene Apps</h2>' +
      '<p class="note">OAuth-Verbindungen sind unabhängig von deinen API-Tokens.</p>' +
      grantList(grants) +
      '</div><div class="panel"><h2>Ältere Tokens</h2><p class="note"><code>ft_</code>-Tokens bleiben gültig, solange du sie nicht widerrufst. Für neue Bot-Verbindungen erstellt diese Seite Talos-Tokens mit <code>stk_v1_</code>.</p></div></aside></div>' +
      '<form method="post" action="/logout"><button type="submit">Abmelden</button></form>',
  );
}
