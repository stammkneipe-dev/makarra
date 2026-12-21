import { escapeHtml } from "../http";
import type { ShareResource, ShareEntry } from "../share-types";
import type { Session, SetEntry, WeeksResponse, WeekStat } from "../types";
import type { TrendResponse } from "../trend-types";
import { studio, header } from "./trainer-studio";

export type View<T> = { readonly [K in keyof T]: View<T[K]> };

export interface Pending {
  readonly id: string;
  readonly resources: readonly ShareResource[];
  readonly expires_at: string;
}

export interface Athlete {
  readonly entry: View<ShareEntry>;
  readonly sessions: readonly View<Session>[];
  readonly stats: View<WeeksResponse> | undefined;
  readonly trend: View<TrendResponse> | undefined;
}

export const labels = { training: "Training", bodyweight: "Körpergewicht", plans: "Pläne" };
export const back = '<a href="/trainer">Zur Trainerübersicht</a>';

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

export function end(path: string, text: string) {
  return `<form method="post" action="/trainer/${path}"><button type="submit">${text}</button></form>`;
}

export function badges(resources: readonly ShareResource[]) {
  return resources.map((area) => `<span class="chip">${labels[area]}</span>`).join("");
}

export function person(row: Athlete) {
  const name = escapeHtml(row.entry.display_name);
  const path = "/trainer/" + encodeURIComponent(row.entry.user_id);

  return `<article class="panel person"><div class="spread"><div class="lineup">
   <span class="stamp" aria-hidden="true">${escapeHtml(row.entry.display_name.slice(0, 1).toUpperCase())}</span>
   <h2><a href="${path}">${name}</a></h2></div><a href="${path}" aria-label="Profil von ${name}">Profil →</a></div>
   ${headline(row)}${badges(row.entry.resources)}</article>`;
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

function weekRow(week: Readonly<WeekStat>, peak: number) {
  const total = count(week);

  return `<div class="row"><div><strong>Ab ${escapeHtml(week.week_start)}</strong>
    <small>Kraft ${week.strength_sessions} · Rad ${week.bike_sessions} · Schwimmen ${week.swim_sessions}</small>
    <div style="background:var(--line);border-radius:8px;margin-top:8px"><div style="background:var(--fill);width:${(100 * total) / peak}%;height:6px;border-radius:8px"></div></div></div><div><strong>${total}</strong><small>Einheiten</small></div></div>`;
}

export function detailPage(row: Athlete, plans = "") {
  const weeks = row.stats?.weeks ?? [];
  const peak = Math.max(1, ...weeks.map((week) => count(week)));

  const activity =
    row.stats === undefined
      ? ""
      : `<section class="panel"><h2>Wochenübersicht</h2>${weeks.map((week) => weekRow(week, peak)).join("")}</section>
  <h2>Letzte Einheiten</h2>${row.sessions.map(workout).join("") || "Noch keine Einheiten."}`;

  const weight =
    row.trend !== undefined && row.trend.points.length > 0
      ? `<section class="panel"><h2>Gewichtsverlauf</h2>${row.trend.points.map((point) => `<div class="row">${escapeHtml(point.measured_on)}<strong>${point.weight_kg} kg</strong></div>`).join("")}</section>`
      : "";

  const side = `<aside><section class="panel"><h2>Freigegeben</h2>${badges(row.entry.resources)}
  <p class="muted">Du kannst diese Freigabe jederzeit verlassen.</p>${end("incoming/" + encodeURIComponent(row.entry.user_id), "Freigabe verlassen")}</section>
  <a class="action" href="/trainer/templates">Planvorlagen öffnen →</a></aside>`;

  return studio(
    "Sportler",
    `${back}${header(row.entry.display_name, "Sportlerprofil")}
    <div class="account-layout"><div><section class="panel accent">${headline(row)}</section>
    ${plans}${activity}${weight}</div>${side}</div>`,
    "athletes",
  );
}
