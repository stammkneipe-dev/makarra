// Header and footer shared by every public page.

export type Visitor = "anonymous" | "signed_in";

/** Where the signed-in header marks the current place. */
export type NavLocation = "overview" | "trainer" | "athletes" | "templates" | "account";

function navItem(href: string, label: string, current: boolean): string {
  return `<a href="${href}"${current ? ' aria-current="page"' : ""}>${label}</a>`;
}

function placeNav(current: NavLocation): string {
  const trainer =
    current === "athletes" || current === "templates"
      ? `<button type="button" popovertarget="trainer-links">Trainer<span> / ${current === "athletes" ? "Sportler" : "Planvorlagen"}</span> ▾</button>
       <div id="trainer-links" popover>
       ${navItem("/trainer", "Sportler", current === "athletes")}
       ${navItem("/trainer/templates", "Planvorlagen", current === "templates")}
       ${navItem("/trainer#freigaben", "Freigaben", false)}</div>`
      : navItem("/trainer", "Trainer", current === "trainer");

  return (
    navItem("/dashboard", "Übersicht", current === "overview") +
    trainer +
    navItem("/dashboard#konto", "Konto", current === "account")
  );
}

function headerLinks(visitor: Visitor, current: NavLocation | undefined): string {
  if (visitor === "anonymous") return '<a href="/mcp-setup">MCP einrichten</a>';

  if (current === undefined) return '<a href="/dashboard">Zum Dashboard</a>';

  return placeNav(current);
}

export function siteHeader(visitor: Visitor, current?: NavLocation): string {
  const links = headerLinks(visitor, current);

  return (
    '<header class="wrap"><a class="brand" href="/">' +
    '<img src="/img/icon-64.png" width="32" height="32" alt="">Makarra</a>' +
    `<nav aria-label="Hauptnavigation"${current === undefined ? "" : ' class="places"'}>` +
    links +
    "</nav></header>"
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
