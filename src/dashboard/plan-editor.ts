import { START_SCRIPT } from "./plan-start";
import { PLAN_EDITOR_ACTIONS } from "./plan-editor-actions";
import { PLAN_EDITOR_RENDER } from "./plan-editor-render";
import { PLAN_EDITOR_SAVE } from "./plan-editor-save";

/** Helpers and state of the plan editor; the browser code is assembled from its parts below. */
const PLAN_EDITOR_CORE = `
(function () {
  const root = document.querySelector(".plans");
  const dataElement = document.querySelector("#plan-data");
  if (!root || !dataElement) return;
  const data = JSON.parse(dataElement.textContent);
  const ownerPath = "/trainer/" + encodeURIComponent(data.owner) + "/plans";
  const ownerName = data.ownerName;
  const today = data.today;
  const catalog = data.catalog;
  const main = root.querySelector(".plan-main");
  const list = root.querySelector(".plan-list");
  const archive = root.querySelector(".plan-archive ol");
  const picker = root.querySelector(".plan-picker");
  const form = main.querySelector(".plan-form");
  const rows = form.querySelector(".exercise-rows");
  const statusLine = form.querySelector(".plan-status");
  const sumLine = form.querySelector(".set-sum");
  const saveButton = form.querySelector(".plan-save");
  const reloadButton = form.querySelector(".plan-reload");
  const deleteButton = form.querySelector(".plan-delete");
  const discardDialog = root.querySelector(".plan-discard-confirm");
  const rowTemplate = root.querySelector("#exercise-row-template");
  const setTemplate = root.querySelector("#set-row-template");
  let plans = data.plans;
  let draft = null;
  let dirty = false;
  let saving = false;
  let lost = false;
  let undo = null;
  let nextKey = 1;
  let requestId = newRequestId();

  function newRequestId() {
    if (window.crypto && window.crypto.randomUUID) return window.crypto.randomUUID();
    return "draft-" + Date.now() + "-" + Math.floor(Math.random() * 1e9);
  }
  function esc(text) {
    return String(text).replace(/[&<>"]/g, function (character) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[character];
    });
  }
  function numberValue(text) {
    const clean = String(text).trim().replace(",", ".");
    if (clean === "") return null;
    const value = Number(clean);
    return Number.isFinite(value) ? value : null;
  }
  function integer(text) {
    const value = numberValue(text);
    return value === null ? null : Math.round(value);
  }
  function clamp(value, low, high) {
    return Math.min(high, Math.max(low, value));
  }
  function sum() {
    return draft
      ? draft.exercises.reduce(function (total, exercise) { return total + exercise.sets.length; }, 0)
      : 0;
  }
  function statusLabel(status) {
    return status === "done" ? "Erledigt" : status === "skipped" ? "Übersprungen" : "Geplant";
  }
  function shortDay(iso) {
    const parts = iso.split("-");
    return parts[2] + "." + parts[1] + ".";
  }
  function longDay(iso) {
    const parts = iso.split("-");
    return parts[2] + "." + parts[1] + "." + parts[0];
  }
  function copySet(set) {
    return { reps: set.reps, weight_kg: set.weight_kg, rest_seconds: set.rest_seconds, duration_s: set.duration_s, distance_m: set.distance_m, level: set.level };
  }
  function allEqual(sets) {
    return sets.every(function (set) {
      return set.reps === sets[0].reps && set.weight_kg === sets[0].weight_kg && set.rest_seconds === sets[0].rest_seconds && set.duration_s === sets[0].duration_s;
    });
  }
  function defaultSet(measure) {
    return measure === "time"
      ? { reps: 1, weight_kg: null, rest_seconds: 90, duration_s: 30, distance_m: null, level: null }
      : { reps: 8, weight_kg: null, rest_seconds: 90, duration_s: null, distance_m: null, level: null };
  }
  function draftFrom(plan) {
    return {
      id: plan.id,
      planned_on: plan.planned_on,
      title: plan.title,
      notes: plan.notes,
      status: plan.status,
      expected_updated_at: plan.updated_at,
      started_at: plan.started_at,
      exercises: plan.exercises.map(function (exercise) {
        const sets = exercise.sets.map(copySet);
        return { key: nextKey++, exercise_id: exercise.exercise_id, name: exercise.name, measure: exercise.measure, notes: exercise.notes, superset: exercise.superset, warmup_sets: exercise.warmup_sets.map(copySet), sets: sets, perSet: !allEqual(sets), locked: sets.length > 20 || exercise.warmup_sets.length > 10 };
      }),
    };
  }
  function blankDraft() {
    return { id: null, planned_on: today, title: "", notes: null, status: "planned", expected_updated_at: null, started_at: null, exercises: [] };
  }
  function readOnly() {
    return lost || (draft !== null && (draft.started_at !== null || draft.status !== "planned"));
  }
  function makeExercise(item) {
    return { key: nextKey++, exercise_id: item.id, name: item.name, measure: item.measure, notes: null, superset: null, warmup_sets: [], sets: [1, 2, 3].map(function () { return defaultSet(item.measure); }), perSet: false, locked: false };
  }
  function setStatus(message, undoable) {
    statusLine.innerHTML = esc(message) + (undoable && undo ? ' <button type="button" class="plan-undo">Rückgängig</button>' : "");
    const button = statusLine.querySelector(".plan-undo");
    if (button) button.onclick = undoRemove;
  }
  function planRow(plan, selected) {
    return '<li><button type="button" class="plan-row' + (selected ? " selected" : "") + '" data-plan-id="' + esc(plan.id) + '" aria-current="' + (selected ? "true" : "false") + '"><time class="mono" datetime="' + esc(plan.planned_on) + '">' + esc(shortDay(plan.planned_on)) + '</time><span class="plan-row-title">' + esc(plan.title) + '</span><span class="plan-row-status">' + statusLabel(plan.status) + '</span></button></li>';
  }
  function renderList() {
    const active = plans.filter(function (plan) { return plan.status === "planned" && plan.planned_on >= today; }).sort(function (a, b) { return a.planned_on.localeCompare(b.planned_on); });
    const rest = plans.filter(function (plan) { return plan.status !== "planned" || plan.planned_on < today; }).sort(function (a, b) { return b.planned_on.localeCompare(a.planned_on); });
    const selectedId = draft ? draft.id : null;
    list.innerHTML = active.map(function (plan) { return planRow(plan, plan.id === selectedId); }).join("");
    archive.innerHTML = rest.map(function (plan) { return planRow(plan, plan.id === selectedId); }).join("");
    root.querySelector(".plan-new").hidden = selectedId === null;
    root.querySelector(".plan-archive summary span:last-child").textContent = rest.length;
    root.querySelector(".picker-label").textContent = active.length + " geplant";
  }
`;

/** The athlete plan editor's browser code: one program, assembled from its parts. */
export const PLAN_EDITOR_SCRIPT =
  PLAN_EDITOR_CORE + START_SCRIPT + PLAN_EDITOR_RENDER + PLAN_EDITOR_ACTIONS + PLAN_EDITOR_SAVE;
