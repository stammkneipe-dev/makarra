import { escapeHtml, htmlPage } from "../http";
import { SITE_ORIGIN } from "./site";

/** One OAuth connection of the user, as the dashboard lists it. */
export interface GrantView {
  readonly id: string;
  readonly clientName: string;
  readonly createdOn: string;
}

const MCP_URL = SITE_ORIGIN + "/mcp";

function mcpSection(): string {
  return (
    "<h2>KI-Agenten (MCP)</h2>" +
    `<p>MCP-Server: <code>${MCP_URL}</code></p>` +
    "<p>In Grok Bot: Add a custom MCP server called makarra at " +
    `<code>${MCP_URL}</code>. Ohne Anmeldung per OAuth geht auch der Header ` +
    "<code>Authorization: Bearer &lt;API-Token&gt;</code>.</p>"
  );
}

function grantList(grants: readonly GrantView[]): string {
  if (grants.length === 0) return "<p>Keine verbundenen Apps.</p>";

  const items = grants.map(
    (grant) =>
      `<li>${escapeHtml(grant.clientName)}, seit ${escapeHtml(grant.createdOn)} ` +
      `<form method="post" action="/oauth/grants/${encodeURIComponent(grant.id)}/revoke">` +
      '<button type="submit">Widerrufen</button></form></li>',
  );

  return "<ul>" + items.join("") + "</ul>";
}

/** The signed-in token page. Shows no training data. */
export function dashboardPage(grants: readonly GrantView[]): string {
  return htmlPage(
    "Makarra",
    '<p><a href="/">Startseite</a></p>' +
      "<h1>Makarra</h1>" +
      "<h2>API-Token</h2>" +
      '<form method="post" action="/tokens">' +
      '<label>Name <input name="name" required maxlength="80" value="iPhone"></label> ' +
      '<button type="submit">Token anlegen</button></form>' +
      mcpSection() +
      "<h3>Verbundene Apps</h3>" +
      grantList(grants) +
      '<form method="post" action="/logout"><button type="submit">Abmelden</button></form>',
  );
}
