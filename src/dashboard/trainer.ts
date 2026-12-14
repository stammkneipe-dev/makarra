import { escapeHtml } from "../http";
import type { ShareResource, ShareEntry } from "../share-types";
import type { Session, SetEntry, WeeksResponse, WeekStat } from "../types";
import type { TrendResponse } from "../trend-types";
import { accountPage } from "./account";

type View<T> = { readonly [K in keyof T]: View<T[K]> };

interface Pending {
  readonly id: string;
  readonly resources: readonly ShareResource[];
  readonly expires_at: string;
}

interface Athlete {
  readonly entry: View<ShareEntry>;
  readonly sessions: readonly View<Session>[];
  readonly stats: View<WeeksResponse> | undefined;
  readonly trend: View<TrendResponse> | undefined;
}

const labels = { training: "Training", bodyweight: "Körpergewicht", plans: "Pläne" };
const back = '<a href="/trainer">Zur Trainerübersicht</a>';
const account = '<a href="/dashboard">Konto</a>';

function areas(resources: readonly ShareResource[]) {
  return (
    '<fieldset style="border:0;padding:0"><legend>Bereiche</legend>' +
    resources
      .map(
        (area) =>
          `<label><input style="width:auto" type="checkbox" checked name="resources" value="${area}"> ${labels[area]}</label>`,
      )
      .join("") +
    "</fieldset>"
  );
}

export function consentPage(
  request: Pending & { readonly display_name: string; readonly email: string },
  code: string,
) {
  return accountPage(
    "Freigabe prüfen",
    `<div class="page-intro"><p class="eyebrow">Traineranfrage</p><h1>Was möchtest du teilen?</h1></div>
 <div class="panel"><h2>${escapeHtml(request.display_name)}</h2><p>${escapeHtml(request.email)}</p>
 ${request.resources.some((area) => area !== "plans") ? "<p>Freigegebene Trainings- oder Gewichtsdaten (bisherige und künftige) kann diese Person nur lesen, nicht ändern.</p>" : ""}
 ${request.resources.includes("plans") ? "<p>Mit „Pläne“ darf diese Person Trainingspläne für dich erstellen und ihre eigenen Pläne samt Status ansehen. Ändern oder löschen darf sie nur offene eigene Pläne. Beim Widerruf endet der Zugriff. Die Pläne bleiben bei dir.</p>" : ""}
 <p>Du kannst die Freigabe jederzeit unter <a href="/trainer#freigaben">Konto → Freigaben</a> widerrufen.</p>
 <form method="post" action="/share/request"><input type="hidden" name="code" value="${escapeHtml(code)}">${areas(request.resources)}
 <button class="primary" name="decision" value="accept">Auswahl freigeben</button> <button name="decision" value="decline">Ablehnen</button></form></div>`,
  );
}

export function decisionPage(message: string) {
  return accountPage(message, `<h1>${escapeHtml(message)}</h1>${account} · ${back}`);
}

export function linkPage(url: string) {
  return accountPage(
    "Sportler einladen",
    `<h1>Sportler einladen</h1><div class="panel"><p>Dieser Link wird nur jetzt angezeigt. Er gilt einmal für sieben Tage. Schicke ihn direkt an eine Person.</p>
 <label>Einladungslink<input readonly id="link" value="${escapeHtml(url)}"></label>
 <button hidden id="copy">Link kopieren</button> <button hidden id="share">Teilen</button><p role="status" id="status"></p></div>${back}
 <script>
 const link=document.querySelector('#link'), copy=document.querySelector('#copy'), share=document.querySelector('#share');
 copy.hidden=!navigator.clipboard;
 share.hidden=!navigator.share;
 copy.onclick=async()=>{link.select();try{await navigator.clipboard.writeText(link.value);document.querySelector('#status').textContent='Link kopiert.'}catch{document.querySelector('#status').textContent='Bitte markierten Link kopieren.'}};
 share.onclick=()=>navigator.share({url:link.value}).catch(()=>link.select());
 </script>`,
  );
}

function count(week: Readonly<WeekStat>) {
  return week.strength_sessions + week.bike_sessions + week.swim_sessions;
}

function headline(row: Athlete) {
  const week = row.stats?.weeks.at(-1);

  const training = week
    ? `<p>Letztes Training: ${escapeHtml(row.sessions[0]?.performed_on ?? "noch keines")} · Diese Woche: ${count(week)}</p>`
    : "";

  const trend = row.trend;

  if (!trend) return training || "<p>Trainingspläne verwalten</p>";
  const weight = trend.latest ? `${trend.latest.weight_kg} kg` : "noch keine Messung";
  const change = trend.window_delta_kg;

  return (
    training +
    `<p>Körpergewicht: ${weight} · 4 Wochen: ${change === null ? "kein Trend" : `${change > 0 ? "+" : ""}${change} kg`}</p>`
  );
}

function end(path: string, text: string) {
  return `<form method="post" action="/trainer/${path}"><button type="submit">${text}</button></form>`;
}

export function trainerPage(
  rows: readonly Athlete[],
  pending: readonly Pending[],
  outgoing: readonly View<ShareEntry>[],
) {
  const cards = rows
    .map(
      (row) =>
        `<article class="panel"><h2><a href="/trainer/${encodeURIComponent(row.entry.user_id)}">${escapeHtml(row.entry.display_name)}</a></h2>${headline(row)}</article>`,
    )
    .join("");

  const links = pending
    .map(
      (item) =>
        `<li class="token-row">${item.resources.map((area) => labels[area]).join(", ")} · bis ${escapeHtml(item.expires_at.slice(0, 10))}${end("withdraw/" + encodeURIComponent(item.id), "Link zurückziehen")}</li>`,
    )
    .join("");

  const grants = outgoing
    .map(
      (item) =>
        `<li class="token-row">${escapeHtml(item.display_name)} · ${item.resources.map((area) => labels[area]).join(", ")}${end("outgoing/" + encodeURIComponent(item.user_id), "Freigabe widerrufen")}</li>`,
    )
    .join("");

  return accountPage(
    "Trainer – Makarra",
    `<div class="page-intro">${account}<h1>Trainer</h1></div><div class="account-layout"><section aria-label="Sportler">${cards || "<p>Noch keine Sportler. Sende einen Link. Sobald jemand zustimmt, siehst du hier die freigegebenen Werte.</p>"}</section>
 <aside><div class="panel"><h2>Sportler einladen</h2><form method="post" action="/trainer/requests">${areas(["training", "bodyweight", "plans"])}<button class="primary">Sportler einladen</button></form></div>
 <div class="panel"><h2>Offene Links</h2>${links ? `<ul class="token-list">${links}</ul>` : "Keine offenen Links."}</div></aside></div>
 <section id="freigaben" class="panel"><h2>Meine Freigaben</h2>${grants ? `<ul class="token-list">${grants}</ul>` : "Du teilst noch keine Daten."}</section>`,
  );
}

function setText(set: View<SetEntry>) {
  const effort = set.duration_s === null ? `${set.reps} Wiederholungen` : `${set.duration_s} s`;
  const weight = set.weight_kg > 0 ? ` mit ${set.weight_kg} kg` : "";
  const distance = set.distance_m === null ? "" : ` · ${set.distance_m} m`;
  const level = set.level === null ? "" : ` · Stufe ${set.level}`;

  return (set.warmup ? "Aufwärmen: " : "") + effort + weight + distance + level;
}

function workout(session: View<Session>) {
  const names = { strength: "Kraft", bike: "Rad", swim: "Schwimmen" };

  const content =
    session.type === "strength"
      ? session.exercises
          .map(
            (exercise) =>
              `<p>${escapeHtml(exercise.exercise_display_name)}: ${[...exercise.warmup_sets, ...exercise.sets].map((set) => setText(set)).join(", ")} ${escapeHtml(exercise.notes ?? "")}</p>`,
          )
          .join("")
      : `<p>${session.duration_min} Minuten${session.type === "bike" ? distanceText(session.distance_km, "km") : distanceText(session.distance_m, "m")}${session.kcal === null ? "" : ` · ${session.kcal} kcal`}</p>`;

  return `<details class="panel"><summary>${escapeHtml(session.performed_on)} · ${names[session.type]}</summary>${content}<p>${escapeHtml(session.notes ?? "")}</p></details>`;
}

function distanceText(distance: number | null, unit: string) {
  return distance === null ? "" : ` · ${distance} ${unit}`;
}

export function detailPage(row: Athlete, plans = "") {
  const weeks = row.stats?.weeks
    .map(
      (week) =>
        `<li>Ab ${escapeHtml(week.week_start)}: ${count(week)} Einheiten · Kraft ${week.strength_sessions}, Rad ${week.bike_sessions}, Schwimmen ${week.swim_sessions}</li>`,
    )
    .join("");

  return accountPage(
    "Sportler – Makarra",
    `<div class="page-intro">${back}<h1>${escapeHtml(row.entry.display_name)}</h1>${headline(row)}</div>
 ${weeks === undefined ? "" : `<section class="panel"><h2>Wochenübersicht</h2><ul>${weeks}</ul></section><h2>Letzte Einheiten</h2>${row.sessions.map(workout).join("") || "Noch keine Einheiten."}`}
 ${row.trend !== undefined && row.trend.points.length > 0 ? `<section class="panel"><h2>Gewichtsverlauf</h2><ul>${row.trend.points.map((point) => `<li>${escapeHtml(point.measured_on)} · ${point.weight_kg} kg</li>`).join("")}</ul></section>` : ""}
 ${plans}${end("incoming/" + encodeURIComponent(row.entry.user_id), "Freigabe verlassen")}`,
  );
}
