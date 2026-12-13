// Header and footer shared by every public page.

export type Visitor = "anonymous" | "signed_in";

export function siteHeader(visitor: Visitor): string {
  const dashboardLink = visitor === "signed_in" ? '<a href="/dashboard">Zum Dashboard</a>' : "";

  return (
    '<header class="wrap"><a class="brand" href="/">' +
    '<img src="/img/icon-64.png" width="32" height="32" alt="">Makarra</a>' +
    '<nav aria-label="Hauptnavigation"><a href="/mcp-setup">MCP einrichten</a>' +
    dashboardLink +
    "</nav>" +
    "</header>"
  );
}

export function siteFooter(): string {
  return (
    '<footer class="wrap"><nav aria-label="Rechtliches">' +
    '<a href="/impressum">Impressum</a>' +
    '<a href="/datenschutz">Datenschutz</a>' +
    '<a href="/support">Support</a>' +
    '<a href="https://privacy.stammkneipe.dev/nutzungsbedingungen/">Nutzungsbedingungen</a>' +
    "</nav><p>Makarra ist ein Projekt von Henry Sachs.</p></footer>"
  );
}
