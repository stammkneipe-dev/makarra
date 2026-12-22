import { escapeHtml } from "../http";
import type { ApiTokenInfo } from "../types";
import { SITE_ORIGIN } from "./site";
import { tokenSection } from "./tokens";
import { stravaPanel } from "./strava";
import { accountPage } from "./account";
import type { DashboardOverview, OverviewPlan } from "../services/overview";

/** One OAuth connection of the user, as the dashboard lists it. */
export interface GrantView {
  readonly id: string;
  readonly clientName: string;
  readonly createdOn: string;
}

export interface TokenView {
  readonly tokens: readonly Readonly<ApiTokenInfo>[];
  readonly partial: boolean;
  readonly now: number;
}

const MCP_URL = SITE_ORIGIN + "/mcp";

const MONTHS = [
  "Januar",
  "Februar",
  "März",
  "April",
  "Mai",
  "Juni",
  "Juli",
  "August",
  "September",
  "Oktober",
  "November",
  "Dezember",
];

const WEEKDAYS = ["Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"];

function parse(iso: string): Date {
  return new Date(iso + "T00:00:00Z");
}

function addDays(iso: string, days: number): string {
  const date = parse(iso);
  date.setUTCDate(date.getUTCDate() + days);

  return date.toISOString().slice(0, 10);
}

function weekday(iso: string): string {
  return WEEKDAYS[(parse(iso).getUTCDay() + 6) % 7] ?? "";
}

function shortDay(iso: string): string {
  return Number(iso.slice(8)) + "." + Number(iso.slice(5, 7)) + ".";
}

function longDay(iso: string): string {
  return (
    Number(iso.slice(8)) +
    ". " +
    (MONTHS[Number(iso.slice(5, 7)) - 1] ?? "") +
    " " +
    iso.slice(0, 4)
  );
}

function kg(value: number): string {
  return value.toLocaleString("de-DE", { maximumFractionDigits: 1 }) + " kg";
}

function count(sessions: Readonly<{ strength: number; bike: number; swim: number }>): number {
  return sessions.strength + sessions.bike + sessions.swim;
}

function nextPlan(overview: Readonly<DashboardOverview>): OverviewPlan | undefined {
  return overview.plans
    .filter((plan) => plan.planned_on >= overview.today)
    .toSorted((a, b) => a.planned_on.localeCompare(b.planned_on))[0];
}

function ticket(overview: Readonly<DashboardOverview>): string {
  const next = nextPlan(overview);

  if (next === undefined)
    return '<article class="ticket"><span class="mono">Als Nächstes</span><div><h2>Noch nichts geplant</h2><p>Sobald eine Einheit ansteht, findest du sie hier.</p></div></article>';

  const author = next.created_by_name === null ? "" : " / von " + escapeHtml(next.created_by_name);

  return `<article class="ticket"><span class="mono">Als Nächstes</span><div><p class="mono">${escapeHtml(weekday(next.planned_on))} · ${longDay(next.planned_on)}</p><h2>${escapeHtml(next.title)}</h2><p>${next.exercise_count} Übungen / ${next.set_count} Sätze${author}</p></div></article>`;
}

function weekStrip(overview: Readonly<DashboardOverview>): string {
  const counts = new Map<string, number>();

  for (const plan of overview.plans)
    counts.set(plan.planned_on, (counts.get(plan.planned_on) ?? 0) + 1);

  const days = Array.from({ length: 7 }, (_, index) => {
    const date = addDays(overview.today, index);
    const planned = counts.get(date) ?? 0;

    const label =
      longDay(date) +
      (planned === 0 ? "" : ", " + planned + (planned === 1 ? " Einheit" : " Einheiten"));

    return `<li${planned === 0 ? "" : ' class="dot"'} aria-label="${label}"><span class="mono">${weekday(date)}</span><b>${Number(date.slice(8))}</b></li>`;
  }).join("");

  const end = addDays(overview.today, 6);

  const agenda = overview.plans
    .filter((plan) => plan.planned_on >= overview.today && plan.planned_on <= end)
    .toSorted((a, b) => a.planned_on.localeCompare(b.planned_on))
    .map(
      (plan) =>
        `<li><span class="mono">${weekday(plan.planned_on)} ${shortDay(plan.planned_on)}</span><strong>${escapeHtml(plan.title)}</strong><small>${plan.exercise_count} Übungen</small></li>`,
    )
    .join("");

  return `<section aria-label="Nächste 7 Tage"><div class="section-heading"><h3>Nächste 7 Tage</h3><small class="mono">${shortDay(overview.today)} – ${shortDay(end)}</small></div><ol class="days">${days}</ol>${agenda === "" ? '<p class="note">Keine Einheiten in den nächsten 7 Tagen.</p>' : '<ol class="agenda">' + agenda + "</ol>"}</section>`;
}

function stats(overview: Readonly<DashboardOverview>): string {
  const week = overview.week;
  const latest = overview.weight?.latest ?? null;
  const delta = overview.weight?.delta_kg ?? null;
  const last = overview.last;

  return `<dl class="metrics">
  <div class="metric"><dt>Diese Woche</dt><dd>${week === undefined ? "–" : count(week)}</dd><p class="note">${week === undefined ? "Keine Woche geladen" : "Kraft " + week.strength + " · Rad " + week.bike + " · Schwimmen " + week.swim}</p></div>
  <div class="metric"><dt>Zuletzt trainiert</dt><dd>${last === undefined ? "–" : escapeHtml(last.label)}</dd><p class="note">${last === undefined ? "Noch keine Einheit" : shortDay(last.performed_on) + " · " + escapeHtml(last.detail)}</p></div>
  <div class="metric"><dt>Körpergewicht</dt><dd>${latest === null ? "–" : kg(latest.weight_kg)}</dd><p class="note">${latest === null ? "Keine Messung" : shortDay(latest.measured_on) + (delta === null ? "" : " · " + (delta > 0 ? "+" : "") + kg(delta) + " in 4 Wochen")}</p></div>
  </dl>`;
}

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

const OVERVIEW_CSS = `
.overview .hero{display:grid;gap:18px;margin:18px 0 26px}
.overview .ticket{display:flex;flex-direction:column;justify-content:space-between;gap:14px;min-height:190px;padding:22px 24px;border-radius:18px;background:var(--kraft);color:#fff}
@media(prefers-color-scheme:dark){.overview .ticket{color:#121212}}
.overview .ticket .mono{font:600 12px/1.4 ui-monospace,SFMono-Regular,Menlo,monospace;letter-spacing:.08em;text-transform:uppercase;opacity:.85}
.overview .ticket h2{margin:2px 0 6px;font-size:clamp(24px,5vw,32px);letter-spacing:-.03em}
.overview .ticket p{margin:0;font-weight:600}
.overview .days{display:grid;grid-template-columns:repeat(7,minmax(0,1fr));gap:4px;list-style:none;padding:0;margin:12px 0}
.overview .days li{display:grid;justify-items:center;gap:2px;padding:8px 0;border:1px solid var(--line);border-radius:10px;font-variant-numeric:tabular-nums}
.overview .days .dot{background:var(--soft);border-color:transparent;color:var(--kraft)}
.overview .days .mono{font:600 11px/1.4 ui-monospace,SFMono-Regular,Menlo,monospace;text-transform:uppercase}
.overview .agenda{list-style:none;padding:0;margin:0}
.overview .agenda li{display:grid;grid-template-columns:76px minmax(0,1fr) auto;gap:8px;align-items:baseline;padding:9px 0;border-top:1px solid var(--line)}
.overview .agenda small{color:var(--ink2)}
.overview .konto{margin-top:26px;border-top:1px solid var(--line);padding-top:6px}
.overview .konto>summary{display:flex;justify-content:space-between;align-items:center;gap:10px;min-height:44px;cursor:pointer}
.overview .konto h2{font-size:20px}
@media(min-width:760px){.overview .hero{grid-template-columns:1.15fr 1fr;align-items:start}}
`;

/** The signed-in overview: training first, account and tokens folded below. */
export function dashboardPage(
  grants: readonly GrantView[],
  tokens: TokenView,
  overview?: DashboardOverview,
): string {
  const active = tokens.tokens.filter(
    (token) =>
      token.revoked_at === null &&
      (token.expires_at === null || Date.parse(token.expires_at) > tokens.now),
  ).length;

  const intro = `<p class="eyebrow">${overview === undefined ? "Dein Makarra" : escapeHtml(weekday(overview.today)) + " · " + longDay(overview.today)}</p><h1>${overview === undefined ? "Tokens &amp; Verbindungen" : "Dein Training"}</h1>`;

  const training =
    overview === undefined
      ? ""
      : `<div class="hero">${ticket(overview)}${weekStrip(overview)}</div>${stats(overview)}`;

  return accountPage(
    overview === undefined ? "Tokens und Verbindungen – Makarra" : "Dein Training – Makarra",
    `<style>${OVERVIEW_CSS}</style><div class="overview"><div class="page-intro">${intro}</div>${training}` +
      `<details class="konto" id="konto"><summary><span><span class="eyebrow">Konto</span><h2>Tokens &amp; Verbindungen</h2></span><span aria-hidden="true">⌄</span></summary>` +
      '<p class="note">Verbinde deinen Coach mit Makarra. Erstelle API-Tokens und behalte den Zugriff deiner Apps im Blick.</p>' +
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
      (overview?.strava === undefined ? "" : stravaPanel(overview.strava)) +
      '<div class="panel"><h2>Verbundene Apps</h2>' +
      '<p class="note">OAuth-Verbindungen sind unabhängig von deinen API-Tokens.</p>' +
      grantList(grants) +
      '</div><div class="panel"><h2>Ältere Tokens</h2><p class="note"><code>ft_</code>-Tokens bleiben gültig, solange du sie nicht widerrufst. Für neue Bot-Verbindungen erstellt diese Seite Talos-Tokens mit <code>stk_v1_</code>.</p></div></aside></div>' +
      '<form method="post" action="/logout"><button type="submit">Abmelden</button></form></details></div>',
    "overview",
  );
}
