import { escapeHtml } from "../http";
import type { NameMapping } from "../domain/import/plan";
import type { ImportSource } from "../domain/import/types";
import type { ImportCounts, ImportReview } from "../services/workout-import";
import { accountPage } from "./account";

const SOURCE_OPTIONS: readonly (readonly [ImportSource, string])[] = [
  ["hevy", "Hevy"],
  ["strong", "Strong"],
  ["fitnotes", "FitNotes"],
];

const BACK = '<a href="/dashboard">Zurück zum Konto</a>';

function sourceLabel(source: ImportSource): string {
  return SOURCE_OPTIONS.find(([value]) => value === source)?.[1] ?? source;
}

function sourceOptions(): string {
  return (
    '<option value="">Automatisch erkennen</option>' +
    SOURCE_OPTIONS.map(([value, label]) => `<option value="${value}">${label}</option>`).join("")
  );
}

/** The upload form; `message` is a parser error from the last try. */
export function importPage(message?: string): string {
  const error =
    message === undefined ? "" : `<p class="notice" role="alert">${escapeHtml(message)}</p>`;

  return accountPage(
    "Training importieren – Makarra",
    '<div class="page-intro"><p class="eyebrow">Umzug</p><h1>Training importieren</h1>' +
      '<p class="lead">Bring deine Trainingshistorie aus einer anderen App mit. Makarra liest die CSV-Exporte von Hevy, Strong und FitNotes, ordnet die Übungen dem Katalog zu und zeigt dir vor dem Import, was übernommen wird.</p></div>' +
      error +
      '<div class="panel"><h2>Datei wählen</h2>' +
      '<p class="note">Exportiere in deiner App unter Einstellungen die Trainingsdaten als CSV. Die Datei bleibt in deinem Konto; Makarra ruft für den Import keine fremden Dienste auf. Dieselbe Datei zweimal zu importieren legt nichts doppelt an.</p>' +
      '<form method="post" action="/import/preview" enctype="multipart/form-data">' +
      `<label>Quelle<select name="source">${sourceOptions()}</select></label>` +
      '<label>CSV-Datei<input type="file" name="file" accept=".csv,text/csv"></label>' +
      '<label>Oder CSV einfügen<textarea name="csv" rows="8" placeholder="Datei oder eingefügter CSV-Text"></textarea></label>' +
      '<button class="primary" type="submit">Datei prüfen</button></form></div>' +
      BACK,
  );
}

function mappedName(values: NameMapping, name: string): string {
  return values.find(([key]) => key === name)?.[1] ?? "";
}

function unmatchedRow(
  entry: Readonly<ImportReview["summary"]["unmatched"][number]>,
  position: number,
  values: NameMapping,
): string {
  const id = "map-" + String(position);

  const suggestion =
    entry.suggestions.length === 0
      ? ""
      : `<p class="token-meta">Vorschlag: ${entry.suggestions.map((name) => escapeHtml(name)).join(", ")}</p>`;

  return (
    `<li class="token-row"><div><strong>${escapeHtml(entry.name)}</strong>` +
    ` <span class="badge">${entry.sets} ${entry.sets === 1 ? "Satz" : "Sätze"}</span></div>` +
    `<div><label for="${id}">Katalog- oder eigene Übung</label>` +
    `<input id="${id}" name="map:${encodeURIComponent(entry.name)}" list="catalog" value="${escapeHtml(mappedName(values, entry.name))}" placeholder="Leer lassen zum Überspringen">` +
    suggestion +
    "</div></li>"
  );
}

function reviewMetrics(review: Readonly<ImportReview>): string {
  return (
    '<dl class="metrics">' +
    `<div class="metric"><dt>Einheiten</dt><dd>${review.summary.workouts}</dd></div>` +
    `<div class="metric"><dt>Sätze</dt><dd>${review.summary.sets}</dd></div>` +
    `<div class="metric"><dt>Bereits importiert</dt><dd>${review.alreadyImported}</dd></div>` +
    `<div class="metric"><dt>Neu</dt><dd>${review.newWorkouts}</dd></div></dl>`
  );
}

/**
 * The review step: what the file holds and one name field per unmatched exercise, backed by one
 * datalist of every catalog and own name. Nothing is written before the commit.
 */
export function importReviewPage(
  review: Readonly<ImportReview>,
  values: NameMapping,
  error?: string,
): string {
  const unmatched = review.summary.unmatched;

  const errorText =
    error === undefined ? "" : `<p class="notice" role="alert">${escapeHtml(error)}</p>`;

  const mapping =
    unmatched.length === 0
      ? '<p class="notice">Alle Übungen wurden im Katalog gefunden.</p>'
      : "<h2>Nicht zugeordnete Übungen</h2>" +
        '<p class="note">Wähle eine Katalog- oder eigene Übung oder lass das Feld leer, um diese Sätze zu überspringen.</p>' +
        '<ul class="token-list">' +
        unmatched.map((entry, position) => unmatchedRow(entry, position, values)).join("") +
        "</ul>";

  return accountPage(
    "Import prüfen – Makarra",
    `<div class="page-intro"><p class="eyebrow">${sourceLabel(review.source)}-Export</p><h1>Import prüfen</h1>` +
      `<p class="lead">${review.summary.workouts} Einheiten mit ${review.summary.sets} Sätzen gefunden${review.summary.skippedRows === 0 ? "" : `, ${review.summary.skippedRows} Zeilen ohne Datum oder Satzwerte übersprungen`}.</p></div>` +
      errorText +
      reviewMetrics(review) +
      `<div class="panel">${mapping}` +
      '<form method="post" action="/import/commit">' +
      `<input type="hidden" name="batch" value="${escapeHtml(review.batchId)}">` +
      '<div class="actions"><button class="primary" name="action" value="import" type="submit">Import starten</button>' +
      '<button name="action" value="cancel" type="submit">Abbrechen</button></div></form></div>' +
      `<datalist id="catalog">${review.names.map((name) => `<option value="${escapeHtml(name)}"></option>`).join("")}</datalist>` +
      BACK,
  );
}

/** After the commit: what landed and what was left out. */
export function importResultPage(counts: Readonly<ImportCounts>): string {
  const skipped =
    counts.skipped === 0
      ? ""
      : `<p>${counts.skipped} Einheiten waren schon importiert und wurden übersprungen.</p>`;

  const skippedSets =
    counts.skippedSets === 0
      ? ""
      : `<p>${counts.skippedSets} Sätze wurden nicht übernommen: unbekannte Übung, Fahrrad-Übung oder ein Wert, den die Übungsart nicht speichert.</p>`;

  const skippedNames =
    counts.skippedNames.length === 0
      ? ""
      : `<p class="token-meta">Nicht zugeordnet: ${counts.skippedNames.map(escapeHtml).join(", ")}</p>`;

  return accountPage(
    "Import fertig – Makarra",
    '<div class="page-intro"><p class="eyebrow">Umzug</p><h1>Import fertig</h1></div>' +
      '<div class="panel">' +
      `<dl class="metrics"><div class="metric"><dt>Einheiten</dt><dd>${counts.imported}</dd></div>` +
      `<div class="metric"><dt>Sätze</dt><dd>${counts.sets}</dd></div></dl>` +
      skipped +
      skippedSets +
      skippedNames +
      "<p>Die Einheiten stehen jetzt in deinem Verlauf, wie selbst geloggte Trainings.</p></div>" +
      '<p><a class="action" href="/import">Weitere Datei importieren</a> · ' +
      '<a class="action" href="/dashboard">Zum Konto</a></p>',
  );
}

/** The expired batch: nothing was imported and the file must be chosen again. */
export function importExpiredPage(): string {
  return accountPage(
    "Import abgelaufen – Makarra",
    '<div class="page-intro"><p class="eyebrow">Umzug</p><h1>Import abgelaufen</h1></div>' +
      '<div class="panel"><p>Die hochgeladene Datei ist nicht mehr zwischengespeichert. Bitte wähle sie erneut.</p></div>' +
      '<a class="action" href="/import">Datei erneut wählen</a>',
  );
}
