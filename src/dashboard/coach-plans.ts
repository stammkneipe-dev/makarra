import {
  ENDURANCE_CSS,
  ENDURANCE_SCRIPT,
  enduranceSheet,
  type PanelEndurancePlan,
} from "./endurance-editor";
import { startSheet, START_STYLES } from "./plan-start";
import type { TrainerTemplate } from "../trainer-template-schemas";
import { escapeHtml } from "../http";
import type { ExerciseMeasure } from "../exercise-types";
import type { PlanStatus } from "../plan-types";
import {
  EXERCISE_SEARCH_CSS,
  exerciseSearchDialog,
  searchEntry,
  EXERCISE_SEARCH_SCRIPT,
  type SearchExercise,
} from "./exercise-search";
import { PLAN_EDITOR_SCRIPT } from "./plan-editor";
import { PLANS_CSS } from "./plan-styles";
import { berlinToday } from "../domain/dates";

export interface PlansPanelOptions {
  readonly owner: string;
  readonly ownerName: string;
  readonly plans: readonly PanelPlan[];
  readonly choices: readonly SearchExercise[];
  readonly templates?: readonly TrainerTemplate[];
  readonly endurance?: readonly PanelEndurancePlan[];
  readonly today?: string;
}

/** The plan fields the workspace reads; a deep-readonly view of the REST plan fits this. */
export interface PanelPlanSet {
  readonly reps: number;
  readonly weight_kg: number | null;
  readonly rest_seconds: number;
  readonly duration_s: number | null;
  readonly distance_m: number | null;
  readonly level: number | null;
}

export interface PanelPlanExercise {
  readonly exercise_id: string;
  readonly exercise_display_name: string;
  readonly exercise_measure: ExerciseMeasure;
  readonly notes: string | null;
  readonly superset: number | null;
  readonly warmup_sets: readonly PanelPlanSet[];
  readonly sets: readonly PanelPlanSet[];
}

export interface PanelPlan {
  readonly id: string;
  readonly planned_on: string;
  readonly title: string;
  readonly notes: string | null;
  readonly status: PlanStatus;
  readonly updated_at: string;
  readonly started_at: string | null;
  readonly exercises: readonly PanelPlanExercise[];
}

/** The editor's JSON: only fields the sheet reads or writes back. */
export interface EditorSet {
  readonly reps: number;
  readonly weight_kg: number | null;
  readonly rest_seconds: number;
  readonly duration_s: number | null;
  readonly distance_m: number | null;
  readonly level: number | null;
}

export interface EditorExercise {
  readonly exercise_id: string;
  readonly name: string;
  readonly measure: ExerciseMeasure;
  readonly notes: string | null;
  readonly superset: number | null;
  readonly warmup_sets: readonly EditorSet[];
  readonly sets: readonly EditorSet[];
}

export interface EditorPlan {
  readonly id: string;
  readonly planned_on: string;
  readonly title: string;
  readonly notes: string | null;
  readonly status: PlanStatus;
  readonly updated_at: string;
  readonly started_at: string | null;
  readonly exercises: readonly EditorExercise[];
}

const STATUS: Readonly<Record<PlanStatus, string>> = {
  planned: "Geplant",
  done: "Erledigt",
  skipped: "Übersprungen",
};

function markup(): string {
  return `<template id="exercise-row-template">
  <li class="exercise-row">
    <div class="exercise-head"><span class="mono exercise-number"></span><strong class="exercise-name"></strong><span class="exercise-meta mono"></span><details class="exercise-menu"><summary aria-label="Aktionen">···</summary><div class="menu-body"><button type="button" data-action="up">Nach oben</button><button type="button" data-action="down">Nach unten</button><button type="button" data-action="replace">Austauschen</button><button type="button" data-action="duplicate">Duplizieren</button><button type="button" data-action="remove">Entfernen</button></div></details></div>
    <div class="exercise-fields"><label>Sätze<input data-field="sets" type="number" min="1" max="20" inputmode="numeric"></label><label class="effort-label">Wdh.<input data-field="effort" inputmode="numeric"></label><label>kg<input data-field="weight_kg" inputmode="decimal"></label><label>Pause (s)<input data-field="rest_seconds" inputmode="numeric"></label></div>
    <button type="button" class="per-set-toggle">Sätze einzeln</button>
    <div class="per-set-rows" hidden></div>
    <details class="warmup" hidden><summary></summary><p class="warmup-rows"></p></details>
    <details class="exercise-note"><summary>Übungsnotiz</summary><textarea maxlength="2000" rows="2"></textarea></details>
  </li>
</template>
<template id="set-row-template">
  <div class="set-row"><span class="mono set-number"></span><label class="set-effort-label">Wdh.<input data-set-field="effort" inputmode="numeric"></label><label>kg<input data-set-field="weight_kg" inputmode="decimal"></label><label>Pause<input data-set-field="rest_seconds" inputmode="numeric"></label><button type="button" data-set-action="copy" aria-label="Satz kopieren">⧉</button><button type="button" data-set-action="remove" aria-label="Satz entfernen">✕</button></div>
</template>
<dialog class="plan-discard-confirm"><strong>Entwurf verwerfen?</strong><p>Deine Änderungen an dieser Einheit gehen verloren.</p><div><button type="button" data-keep>Weiter bearbeiten</button><button type="button" class="primary" data-discard>Entwurf verwerfen</button></div></dialog>
<form class="plan-delete-form" method="post" hidden></form>`;
}

function shortDay(iso: string): string {
  const [, month = "", day = ""] = iso.split("-");

  return day + "." + month + ".";
}

function editorSet(set: Readonly<PanelPlanSet>): EditorSet {
  return {
    reps: set.reps,
    weight_kg: set.weight_kg,
    rest_seconds: set.rest_seconds,
    duration_s: set.duration_s,
    distance_m: set.distance_m,
    level: set.level,
  };
}

function editorExercise(exercise: Readonly<PanelPlanExercise>): EditorExercise {
  return {
    exercise_id: exercise.exercise_id,
    name: exercise.exercise_display_name,
    measure: exercise.exercise_measure,
    notes: exercise.notes,
    superset: exercise.superset,
    warmup_sets: exercise.warmup_sets.map(editorSet),
    sets: exercise.sets.map(editorSet),
  };
}

function editorPlan(plan: Readonly<PanelPlan>): EditorPlan {
  return {
    id: plan.id,
    planned_on: plan.planned_on,
    title: plan.title,
    notes: plan.notes,
    status: plan.status,
    updated_at: plan.updated_at,
    started_at: plan.started_at,
    exercises: plan.exercises.map(editorExercise),
  };
}

function row(plan: Readonly<PanelPlan>, selected: boolean): string {
  return `<li><button type="button" class="plan-row${selected ? " selected" : ""}" data-plan-id="${escapeHtml(plan.id)}" aria-current="${selected ? "true" : "false"}"><time class="mono" datetime="${escapeHtml(plan.planned_on)}">${shortDay(plan.planned_on)}</time><span class="plan-row-title">${escapeHtml(plan.title)}</span><span class="plan-row-status">${STATUS[plan.status]}</span></button></li>`;
}

function setSummary(exercise: Readonly<PanelPlanExercise>): string {
  const first = exercise.sets[0];

  if (first === undefined) return "Keine Sätze";

  const effort =
    exercise.exercise_measure === "time" ? first.duration_s + " s" : first.reps + " Wdh.";

  const weight = first.weight_kg === null ? "" : " · " + first.weight_kg + " kg";

  return exercise.sets.length + " × " + effort + weight + " · " + first.rest_seconds + " s Pause";
}

function staticRows(exercises: readonly PanelPlanExercise[]): string {
  return exercises
    .map(
      (exercise) =>
        `<li class="static-row"><strong>${escapeHtml(exercise.exercise_display_name)}</strong> <span class="mono">${escapeHtml(setSummary(exercise))}</span></li>`,
    )
    .join("");
}

function lockedReason(plan: Readonly<PanelPlan>): string {
  if (plan.started_at !== null)
    return "Diese Einheit wurde gestartet. Sie lässt sich nicht mehr ändern.";

  if (plan.status === "done") return "Diese Einheit ist erledigt und nur noch lesbar.";

  if (plan.status === "skipped") return "Diese Einheit wurde übersprungen und ist nur noch lesbar.";

  return "";
}

function sheet(plan: Readonly<PanelPlan> | null, base: string, today: string): string {
  const locked = plan === null ? "" : lockedReason(plan);
  const action = plan === null ? base : base + "/" + encodeURIComponent(plan.id);
  const title = plan === null ? "" : escapeHtml(plan.title);
  const date = plan === null ? today : escapeHtml(plan.planned_on);
  const notes = plan === null || plan.notes === null ? "" : escapeHtml(plan.notes);
  const heading = plan === null ? "Neue Einheit" : escapeHtml(plan.title);
  const kicker = plan === null ? "Entwurf" : STATUS[plan.status];

  const sum =
    plan === null ? 0 : plan.exercises.reduce((total, item) => total + item.sets.length, 0);

  const disabled = locked === "" ? "" : " disabled";

  return `<form class="plan-form plan-sheet"${plan === null ? " hidden" : ""} method="post" action="${action}" novalidate>
  <div class="plan-head"><div><p class="plan-kicker mono">${kicker}</p><h3>${heading}</h3></div><button type="button" class="plan-delete"${plan === null || locked !== "" ? " hidden" : ""}>Einheit löschen</button></div>
  <div class="plan-meta"><label>Titel<input name="title" placeholder="z. B. Oberkörper A" required maxlength="120" value="${title}"${disabled}></label>
  <label>Trainingstag<input type="date" name="planned_on" required value="${date}"${disabled}></label></div><label>Notiz (optional)<textarea name="notes" rows="1" maxlength="2000"${disabled}>${notes}</textarea></label>
  <p class="plan-reason">${locked}</p>
  <div class="exercise-bar"><p class="mono"><span class="set-sum">${sum}</span> Arbeitssätze</p><button type="button" class="plan-add"${disabled}>${plan === null ? "Erste Übung hinzufügen" : "Übung hinzufügen"}</button></div>
  <ol class="exercise-rows">${plan === null ? "" : staticRows(plan.exercises)}</ol>
  <div class="plan-actions"><output class="plan-status" role="status"></output><button type="button" class="plan-reload" hidden>Neu laden</button><button type="button" class="plan-reset">Zurücksetzen</button><button type="submit" class="primary plan-save"${disabled}>Speichern</button></div>
  <div class="plan-actions-spacer" aria-hidden="true"></div>
  </form>`;
}

/** The athlete's plan workspace; the route only renders it with the plans grant. */
export function plansPanel(options: PlansPanelOptions): string {
  const { owner, ownerName, plans, choices } = options;
  const today = options.today ?? berlinToday(Date.now());
  const base = "/trainer/" + encodeURIComponent(owner) + "/plans";

  const active = plans
    .filter((plan) => plan.status === "planned" && plan.planned_on >= today)
    .toSorted((a, b) => a.planned_on.localeCompare(b.planned_on));

  const archived = plans
    .filter((plan) => plan.status !== "planned" || plan.planned_on < today)
    .toSorted((a, b) => b.planned_on.localeCompare(a.planned_on));

  const selected = active[0] ?? null;

  const data = JSON.stringify({
    owner,
    ownerName,
    today,
    plans: plans.map((plan) => editorPlan(plan)),
    endurance: options.endurance ?? [],
    workouts:
      options.templates?.flatMap(({ title, workouts }) =>
        workouts.map((workout) => ({ ...workout, template: title })),
      ) ?? [],
    catalog: choices.map((choice) => searchEntry(choice)),
  }).replaceAll("<", "\\u003c");

  return `<section class="plans" aria-labelledby="plans-title"><style>${PLANS_CSS}${START_STYLES}${ENDURANCE_CSS}${EXERCISE_SEARCH_CSS}</style>
  <div class="plans-layout">
  <aside class="plans-aside">
  <div class="plans-head"><h2 id="plans-title">Von dir geplant</h2><button type="button" class="plan-new"${plans.length === 0 ? " hidden" : ""}>+ Neue Einheit</button></div>
  <details class="plan-picker" open>
  <summary><span class="mono">Termine</span><span class="picker-label">${active.length} geplant</span></summary>
  <ol class="plan-list" aria-label="Geplante Einheiten">${active.map((plan) => row(plan, plan.id === selected?.id)).join("")}</ol>
  <details class="plan-archive"><summary class="mono"><span>Archiv</span><span>${archived.length}</span></summary><ol>${archived.map((plan) => row(plan, false)).join("")}</ol></details>
  </details><details class="endurance-picker" open><summary class="mono"><span>Ausdauer</span><span class="endurance-count">${options.endurance?.length ?? 0}</span></summary><ol class="endurance-list" aria-label="Ausdauerpläne"></ol></details><a class="plan-library" href="/trainer/templates">Planvorlagen →</a></aside>
  <div class="plan-main">${startSheet(today, plans.length === 0)}${enduranceSheet(today)}${sheet(selected ?? archived[0] ?? null, base, today)}</div>
  </div>
  ${markup()}
  ${exerciseSearchDialog()}
  <noscript><details class="panel"><summary>Plan erstellen</summary><form method="post" action="${base}"><label>Titel<input name="title" required maxlength="120"></label><label>Trainingstag<input type="date" name="planned_on" required></label><p>Übungen bearbeitest du im Browser-Editor.</p><button>Plan erstellen</button></form></details></noscript>
  </section>
  <script id="plan-data" type="application/json">${data}</script>
  <script>${EXERCISE_SEARCH_SCRIPT}\n${PLAN_EDITOR_SCRIPT}\n${ENDURANCE_SCRIPT}</script>`;
}
