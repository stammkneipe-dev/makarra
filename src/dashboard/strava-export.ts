import type { StravaPreview } from "../domain/strava-preview";
import { escapeHtml } from "../http";
import type { StravaVisibilityChoice } from "../strava-schemas";
import type { Session } from "../types";
import { accountPage } from "./account";
import { sessionLine, statusBox, type DeepReadonly, type StravaExportState } from "./strava";

export type StravaFormValues = Readonly<{
  startLocal: string;
  offsetMinutes: number;
  elapsedMinutes: string;
  visibility: StravaVisibilityChoice;
}>;

function offsetLabel(minutes: number): string {
  const sign = minutes < 0 ? "-" : "+";
  const absolute = Math.abs(minutes);

  return (
    "UTC" +
    sign +
    String(Math.floor(absolute / 60)).padStart(2, "0") +
    ":" +
    String(absolute % 60).padStart(2, "0")
  );
}

function issueLabel(issue: Readonly<{ field: string; problem: string }>): string {
  switch (issue.problem) {
    case "planned_only":
      return "Nur eine geplante Einheit, kein Training.";
    case "invalid_datetime":
      return "Datum oder Uhrzeit ist ungültig.";
    case "missing_offset":
      return "Der UTC-Versatz fehlt.";
    case "invalid_offset":
      return "Der UTC-Versatz ist ungültig.";
    case "not_performed_on":
      return "Der Start liegt nicht am Trainingstag.";
    case "not_positive":
      return "Die Dauer muss größer als null sein.";
    case "invalid_distance":
      return "Die Distanz ist ungültig.";
    case "incomplete":
      return "Die Vorschau ist unvollständig.";
    case "invalid":
      return "Die Vorschau ist ungültig.";
    case "not_confirmed":
      return "Die Einheit ist nicht bestätigt.";
    case "invalid_local":
      return "Der Start ist ungültig.";
    case "empty":
      return "Der Name fehlt.";
    default:
      return issue.field + ": " + issue.problem;
  }
}

function previewBlock(preview: Readonly<StravaPreview>): string {
  if (preview.status === "incomplete")
    return (
      '<p class="notice" role="status">Noch ergänzen: ' +
      preview.missing.map((field) => (field === "start" ? "Startzeit" : "Dauer")).join(", ") +
      ".</p>"
    );

  if (preview.status === "invalid")
    return (
      '<div class="notice" role="alert"><ul>' +
      preview.issues.map((issue) => "<li>" + escapeHtml(issueLabel(issue)) + "</li>").join("") +
      "</ul></div>"
    );

  const summary = preview.summary;

  const distance =
    summary.distance_m === null ? "" : " · " + (summary.distance_m / 1000).toFixed(1) + " km";

  const minutes = Math.floor(summary.elapsed_s / 60);
  const seconds = summary.elapsed_s % 60;

  return (
    '<div class="notice" role="status"><strong>Vorschau</strong><ul>' +
    "<li>Sportart: " +
    escapeHtml(summary.sport) +
    "</li>" +
    "<li>Titel: " +
    escapeHtml(summary.title) +
    "</li>" +
    "<li>Start: " +
    escapeHtml(summary.start.local) +
    " " +
    offsetLabel(summary.start.utc_offset_s) +
    "</li>" +
    "<li>Dauer: " +
    escapeHtml(minutes + " Min. " + seconds + " Sek.") +
    distance +
    "</li>" +
    "<li>Sichtbarkeit: wie unten gewählt</li>" +
    "</ul></div>"
  );
}

function visibilityField(value: StravaVisibilityChoice): string {
  const option = (choice: StravaVisibilityChoice, label: string, hint: string): string =>
    '<label><input type="radio" name="visibility" value="' +
    choice +
    '"' +
    (value === choice ? " checked" : "") +
    "> " +
    label +
    ' <span class="note">' +
    hint +
    "</span></label>";

  return (
    option("account_default", "Strava-Standard", "Kann je nach Konto öffentlich sein.") +
    option("followers_only", "Nur Follower", "Nur deine Follower sehen die Aktivität.") +
    option("only_me", "Nur ich", "Privat, die strengste Auswahl.")
  );
}

/** The fields the user confirms; nothing here is prefilled from the session except the choice. */
function exportForm(
  session: DeepReadonly<Session>,
  preview: Readonly<StravaPreview> | undefined,
  values: Readonly<StravaFormValues>,
): string {
  const send =
    preview?.status === "ready"
      ? '<button class="primary" type="submit" name="action" value="send">Jetzt senden</button>'
      : "";

  return (
    '<form method="post" action="/strava/export/' +
    encodeURIComponent(session.id) +
    '">' +
    '<label for="start-local">Start (Ortszeit)<input id="start-local" type="datetime-local" name="start_local" required value="' +
    escapeHtml(values.startLocal) +
    '"></label>' +
    '<label for="offset">UTC-Versatz in Minuten<input id="offset" type="number" name="utc_offset_min" min="-720" max="840" step="15" required value="' +
    String(values.offsetMinutes) +
    '"></label>' +
    '<p class="note">Beispiel: 60 für UTC+1 im Winter, 120 für UTC+2 im Sommer.</p>' +
    '<label for="elapsed">Dauer in Minuten<input id="elapsed" type="number" name="elapsed_min" min="1" max="1440" step="1" value="' +
    escapeHtml(values.elapsedMinutes) +
    '"></label>' +
    "<fieldset><legend>Sichtbarkeit</legend>" +
    visibilityField(values.visibility) +
    "</fieldset>" +
    '<button type="submit" name="action" value="preview">Vorschau</button>' +
    send +
    "</form>"
  );
}

/** A sent or reserved session never shows the form again; that is the duplicate guard in the UI. */
function formBlock(
  session: DeepReadonly<Session>,
  preview: Readonly<StravaPreview> | undefined,
  values: Readonly<StravaFormValues>,
  record: Readonly<StravaExportState> | undefined,
  connected: boolean,
): string {
  if (record !== undefined) return statusBox(record);

  if (connected) return exportForm(session, preview, values);

  return '<p class="notice">Verbinde zuerst Strava.</p><p><a class="action" href="/strava/connect">Mit Strava verbinden</a></p>';
}

/** One session: the form, the preview after "Vorschau", and the fixed result once sent. */
export function stravaExportPage(
  session: DeepReadonly<Session>,
  preview: Readonly<StravaPreview> | undefined,
  values: Readonly<StravaFormValues>,
  record: Readonly<StravaExportState> | undefined,
  connected: boolean,
): string {
  const form = formBlock(session, preview, values, record, connected);

  return accountPage(
    "Einheit exportieren – Makarra",
    '<div class="page-intro"><p class="eyebrow">Export</p><h1>' +
      escapeHtml(sessionLine(session)) +
      "</h1></div>" +
      (preview === undefined ? "" : previewBlock(preview)) +
      '<div class="panel">' +
      form +
      "</div>" +
      '<p><a href="/strava/export">Zurück zur Auswahl</a> · <a href="/dashboard">Zum Konto</a></p>',
  );
}
