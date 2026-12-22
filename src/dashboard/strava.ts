import { escapeHtml } from "../http";
import type { StravaExportRow } from "../strava-schemas";
import type { Session } from "../types";
import { accountPage } from "./account";

/** What the dashboard panel shows; absent while the deployment has no Strava credentials. */
export type StravaPanelView = Readonly<{
  connected: boolean;
  connectedAt: string | null;
}>;

/** A stored session read-only to every depth, so no function here can change it. */
export type DeepReadonly<T> = T extends readonly (infer U)[]
  ? readonly DeepReadonly<U>[]
  : T extends object
    ? { readonly [K in keyof T]: DeepReadonly<T[K]> }
    : T;

function day(iso: string): string {
  return escapeHtml(iso.slice(0, 10));
}

/** The Konto panel: connection state, connect or disconnect, and the export entry. */
export function stravaPanel(view: Readonly<StravaPanelView>): string {
  const action = view.connected
    ? '<form method="post" action="/strava/disconnect"><button class="danger" type="submit">Verbindung trennen</button></form>' +
      '<p class="note">Trennen widerruft den Zugang, löscht die Tokens und stoppt wartende Sendungen. Bereits gesendete Aktivitäten bleiben bei Strava.</p>'
    : '<a class="action" href="/strava/connect">Mit Strava verbinden</a>' +
      '<p class="note">Makarra fragt nur die Berechtigung zum Anlegen einer Aktivität an (<code>activity:write</code>) und liest keine Strava-Daten.</p>';

  const status = view.connected
    ? "<p><strong>Verbunden</strong>" +
      (view.connectedAt === null ? "" : " seit " + day(view.connectedAt)) +
      "</p>"
    : "<p><strong>Nicht verbunden</strong></p>";

  return (
    '<div class="panel"><h2>Strava</h2>' +
    status +
    action +
    '<p><a href="/strava/export">Zu Strava exportieren</a></p></div>'
  );
}

function sportLabel(session: DeepReadonly<Session>): string {
  if (session.type === "bike") return "Rad";

  if (session.type === "swim") return "Schwimmen";

  return "Kraft";
}

export function sessionLine(session: DeepReadonly<Session>): string {
  const parts = [day(session.performed_on), sportLabel(session)];

  if (session.type === "strength") parts.push(session.exercises.length + " Übungen");
  else parts.push(session.duration_min + " Min.");

  return parts.join(" · ");
}

/** The only export fields a page shows; a full row or the API record both satisfy it. */
export type StravaExportState = Readonly<{
  status: "pending" | "sent" | "unknown" | "failed";
  strava_activity_id: string | null;
}>;

const STATUS: Readonly<Record<StravaExportState["status"], string>> = {
  pending: "Sendung läuft oder wurde unterbrochen. Bitte in Strava prüfen, nicht erneut senden.",
  sent: "Gesendet.",
  unknown: "Ergebnis unklar. Bitte in Strava prüfen, nicht erneut senden.",
  failed: "Von Strava abgelehnt. Keine erneute Sendung.",
};

export function statusBox(record: Readonly<StravaExportState>): string {
  const detail =
    record.status === "sent" && record.strava_activity_id !== null
      ? " Aktivität " + escapeHtml(record.strava_activity_id) + "."
      : "";

  return '<p class="notice" role="status">' + escapeHtml(STATUS[record.status]) + detail + "</p>";
}

/** The export entry: recent own sessions, each with its export state. */
export function stravaExportListPage(
  sessions: readonly DeepReadonly<Session>[],
  exports: readonly Readonly<StravaExportRow>[],
  view: Readonly<StravaPanelView>,
): string {
  const bySession = new Map(exports.map((record) => [record.session_id, record]));

  const connection = view.connected
    ? ""
    : '<p class="notice">Verbinde zuerst Strava im Konto unten.</p><p><a class="action" href="/strava/connect">Mit Strava verbinden</a></p>';

  const rows =
    sessions.length === 0
      ? '<p class="empty">Noch keine Einheiten.</p>'
      : "<ul>" +
        sessions
          .map((session) => {
            const record = bySession.get(session.id);
            const state = record === undefined ? "" : " · " + escapeHtml(record.status);

            return (
              '<li><a href="/strava/export/' +
              encodeURIComponent(session.id) +
              '">' +
              sessionLine(session) +
              "</a>" +
              state +
              "</li>"
            );
          })
          .join("") +
        "</ul>";

  return accountPage(
    "Zu Strava exportieren – Makarra",
    '<div class="page-intro"><p class="eyebrow">Export</p><h1>Zu Strava exportieren</h1>' +
      '<p class="lead">Jede Einheit wird einmal gesendet. Vor dem Senden prüfst du Startzeit, Dauer und Sichtbarkeit.</p></div>' +
      connection +
      '<div class="panel"><h2>Deine Einheiten</h2>' +
      rows +
      "</div>" +
      '<p><a href="/dashboard">Zurück zum Konto</a></p>',
  );
}
