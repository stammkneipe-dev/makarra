import { escapeHtml } from "../http";
import type {
  CatalogItem,
  SavedTemplate,
  Target,
  TrainerTemplate,
} from "../trainer-template-schemas";
import { linkControls } from "./trainer";
import { header, studio, day as calendarDay } from "./trainer-studio";

const ROOT = "/trainer/templates";
const back = `<a href="${ROOT}">Alle Planvorlagen</a>`;

function frequency(plan: TrainerTemplate) {
  return `${plan.weeks} ${plan.weeks === 1 ? "Woche" : "Wochen"} · ${plan.sessions_per_week}× pro Woche · ${plan.sessions_per_week * plan.weeks} ${plan.sessions_per_week * plan.weeks === 1 ? "Termin" : "Termine"}`;
}

function card(row: SavedTemplate) {
  const plan = row.definition;
  const path = ROOT + "/" + row.id;

  const rotation = plan.workouts
    .map((_, index) => `<span>${String.fromCodePoint(65 + index)}</span>`)
    .join("");

  return `<article class="panel">
    <span class="letter">Privat · ${calendarDay(row.updated_at)}</span>
    <h2><a href="${path}">${escapeHtml(plan.title)}</a></h2>
    <p class="muted">${frequency(plan)}</p>
    <div class="rotation" aria-label="Reihenfolge">${rotation}</div>
    <p>${plan.workouts.map((day) => escapeHtml(day.title)).join(" · ")}</p>
    <a class="action" href="${path}">Ansehen &amp; teilen →</a>
  </article>`;
}

export function libraryPage(rows: readonly SavedTemplate[]) {
  const action = `<a class="action primary" href="${ROOT}/new">+ Neue Vorlage</a>`;

  const empty = `<section class="panel accent"><h2>Dein erster Trainingsplan</h2>
    <p>Beginne mit zwei Einheiten im Wechsel. Lege Wochen, Häufigkeit und Zielwerte fest. Du kannst dieselbe Vorlage an mehrere Personen schicken.</p></section>`;

  return studio(
    "Planvorlagen",
    header("Planvorlagen", "Trainerbereich", action) +
      `<p class="lead">Deine Vorlagen bleiben privat. Für jede Person erstellst du einen eigenen Link zu einer Kopie.</p>
    ${rows.length === 0 ? empty : `<div class="stack">${rows.map((row) => card(row)).join("")}</div>`}`,
    "templates",
  );
}

function exercise(target: Target, catalog: readonly CatalogItem[]) {
  const name =
    catalog.find((entry) => entry.id === target.exercise_id)?.name ?? "Übung nicht verfügbar";

  const weight = target.suggested_weight_kg;

  return `<div class="row"><div>${escapeHtml(name)}</div><div><strong>${target.sets} × ${target.reps}${weight === null ? "" : " · " + String(weight).replace(".", ",") + " kg"}</strong><small>${target.rest_seconds} s Pause</small></div></div>`;
}

function overview(plan: TrainerTemplate, catalog: readonly CatalogItem[]) {
  const days = plan.workouts
    .map(
      (day, index) => `<section class="panel">
    <div class="lineup"><span class="stamp">${String.fromCodePoint(65 + index)}</span>
    <h2>${escapeHtml(day.title)}</h2></div>
    ${day.exercises.map((target) => exercise(target, catalog)).join("")}
  </section>`,
    )
    .join("");

  return `<div><p><strong>${frequency(plan)}</strong></p><p style="white-space:pre-line">${escapeHtml(plan.description ?? "")}</p>${days}
    <p class="muted">Die Einheiten wiederholen sich der Reihe nach. Gewichte gelten je Kurzhantel. Ohne Angabe zählt dein letztes Gewicht, sofern vorhanden.</p></div>`;
}

type Link = { readonly id: string; readonly expires_at: string; readonly title: string };

function pending(links: readonly Link[]) {
  const items = links.map(
    (
      link,
    ) => `<li class="token-row"><div><strong>${escapeHtml(link.title)}</strong><small>Link ${link.id.slice(0, 6)} · bis ${calendarDay(link.expires_at)}</small></div>
    <form method="post" action="${ROOT}/links/${link.id}/revoke"><button>Zurückziehen</button></form></li>`,
  );

  return `<div class="panel"><h2>Offene Links</h2>${items.length === 0 ? '<p class="muted">Keine offenen Links.</p>' : `<ul class="token-list">${items.join("")}</ul>`}</div>`;
}

export function templatePage(
  row: SavedTemplate,
  catalog: readonly CatalogItem[],
  links: readonly Link[],
) {
  const path = ROOT + "/" + row.id;

  const actions = `<div class="lineup"><a class="action" href="${path}/edit">Bearbeiten</a>
    <form method="post" action="${path}/duplicate"><button>Duplizieren</button></form></div>`;

  return studio(
    row.definition.title,
    back +
      header(row.definition.title, "Private Vorlage", actions) +
      `<div class="account-layout">${overview(row.definition, catalog)}<aside>
    <section class="panel accent"><h2>Kopie teilen</h2><p>Ein Link gilt einmal für sieben Tage. Wer ihn zuerst angemeldet annimmt, erhält den jetzigen Stand.</p>
    <p>Änderungen an der Vorlage bleiben bei dir. Du bekommst keinen Zugriff auf Trainingsdaten.</p>
    <form method="post" action="${path}/share"><button class="primary">Link für eine Person erstellen</button></form></section>
    ${pending(links)}</aside></div>`,
    "templates",
  );
}

export function templateLinkPage(id: string, link: { readonly id: string; readonly url: string }) {
  return studio(
    "Kopie teilen",
    header("Kopie teilen", "Link " + link.id.slice(0, 6)) +
      `<section class="panel"><p>Schick diesen Link direkt an eine Person. Du siehst ihn nur jetzt. Er gilt einmal für sieben Tage.</p>
    ${linkControls(link.url)}</section>
    <div class="lineup"><a class="action" href="${ROOT}/${id}">Zur Vorlage</a>
    <form method="post" action="${ROOT}/${id}/share"><button class="primary">Link für weitere Person erstellen</button></form></div>`,
    "templates",
  );
}

type Offer = {
  readonly display_name: string;
  readonly snapshot: TrainerTemplate;
  readonly expires_at: string;
};

export function previewPage(offer: Offer, catalog: readonly CatalogItem[], code: string) {
  return studio(
    "Plan prüfen",
    header(offer.snapshot.title, "Trainingsplan von " + offer.display_name) +
      `<div class="account-layout">${overview(offer.snapshot, catalog)}
    <aside class="panel accent"><h2>Eigene Kopie speichern?</h2>
    <p>Der Plan erscheint in deinen Programmen. Dein laufendes Programm bleibt aktiv. Du entscheidest selbst, wann du startest.</p>
    <p>Du gibst keine Daten frei. Deine Kopie bleibt unabhängig von der Vorlage.</p>
    <form method="post" action="/trainer/import"><input type="hidden" name="code" value="${escapeHtml(code)}">
    <button class="primary">In meine Programme übernehmen</button></form>
    <p><a href="/dashboard">Jetzt nicht</a></p><small>Gültig bis ${calendarDay(offer.expires_at)}</small></aside></div>`,
    "preview",
  );
}

export function copiedPage(title: string) {
  return studio(
    "Programm gespeichert",
    header("Programm gespeichert", "Deine Bibliothek") +
      `<section class="panel"><p>Du findest „${escapeHtml(title)}“ in der App unter <strong>Programme</strong>. Dort kannst du deine Trainingstage wählen und das Programm starten.</p>
    <p>Dein laufendes Programm bleibt unverändert.</p><a class="action" href="/dashboard">Zum Dashboard</a></section>`,
    "preview",
  );
}
