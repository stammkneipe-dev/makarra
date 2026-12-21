/** The endurance sheet's setup: state, helpers, open, fill. */
export const ENDURANCE_CORE = `
(function () {
  const root = document.querySelector(".plans");
  const dataElement = document.querySelector("#plan-data");
  if (!root || !dataElement) return;
  const data = JSON.parse(dataElement.textContent);
  const ownerPath = "/trainer/" + encodeURIComponent(data.owner) + "/endurance-plans";
  const main = root.querySelector(".plan-main");
  const start = main.querySelector(".plan-start");
  const strengthForm = main.querySelector(".plan-form");
  const form = main.querySelector(".endurance-form");
  if (!form) return;
  const blocksList = form.querySelector(".endurance-blocks");
  const summaryLine = form.querySelector(".endurance-summary");
  const totalLine = form.querySelector(".endurance-total");
  const statusLine = form.querySelector(".endurance-status");
  const deleteButton = form.querySelector(".endurance-delete");
  const listElement = root.querySelector(".endurance-list");
  const countElement = root.querySelector(".endurance-count");
  let state = null;
  let lastSummary = null;
  let requestId = newRequestId();
  let timer = null;
  let generation = 0;

  function newRequestId() {
    if (window.crypto && window.crypto.randomUUID) return window.crypto.randomUUID();
    return "endurance-" + Date.now() + "-" + Math.floor(Math.random() * 1e9);
  }
  function esc(text) {
    return String(text).replace(/[&<>"]/g, function (character) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[character];
    });
  }
  function integer(text) {
    const clean = String(text === undefined || text === null ? "" : text).trim().replace(",", ".");
    if (clean === "") return null;
    const value = Number(clean);
    return Number.isFinite(value) ? Math.round(value) : null;
  }
  function or(value, fallback) {
    return value === undefined || value === null || value === "" ? fallback : value;
  }
  function clamp(value, low, high) { return Math.min(high, Math.max(low, value)); }
  function clock(seconds) {
    const whole = Math.max(0, Math.round(seconds));
    const hours = Math.floor(whole / 3600);
    const minutes = Math.floor((whole % 3600) / 60);
    const rest = whole % 60;
    return (hours > 0 ? hours + ":" + String(minutes).padStart(2, "0") : String(minutes)) + ":" + String(rest).padStart(2, "0");
  }
  function meters(value) { return value.toLocaleString("de-DE") + " m"; }
  function shortDay(iso) { const parts = iso.split("-"); return parts[2] + "." + parts[1] + "."; }
  function disciplineLabel(value) { return value === "bike" ? "Rad" : value === "swim" ? "Schwimmen" : "Laufen"; }
  function say(message) { statusLine.textContent = message; }

  function blankStep(role) {
    return {
      role: role,
      measure: "time",
      duration_s: role === "warmup" || role === "cooldown" ? 600 : 300,
      distance_m: "",
      target_kind: "",
      target_value: "",
      recovery_kind: "stationary",
      send_off_s: "",
    };
  }
  function blankBlock() { return { repeat: 1, steps: [blankStep("work")] }; }

  function open(discipline, day) {
    state = {
      id: null,
      revision: null,
      planned_on: day,
      title: "",
      notes: null,
      discipline: discipline,
      pool_length_m: 25,
      blocks: [blankBlock()],
    };
    requestId = newRequestId();
    lastSummary = null;
    start.hidden = true;
    strengthForm.hidden = true;
    form.hidden = false;
    deleteButton.hidden = true;
    summaryLine.textContent = "";
    say("");
    fill();
    renderBlocks();
    preview();
    form.elements.title.focus();
  }
  window.openEnduranceEditor = open;

  function fill() {
    form.elements.discipline.value = state.discipline;
    form.elements.planned_on.value = state.planned_on;
    form.elements.title.value = state.title || "";
    form.elements.notes.value = state.notes || "";
    form.elements.pool_length_m.value = String(state.pool_length_m || 25);
    form.querySelector(".endurance-pool").hidden = state.discipline !== "swim";
    form.querySelector(".plan-head h3").textContent = state.id === null ? "Neue Ausdauereinheit" : state.title || "Ausdauereinheit";
  }
  function syncMeta() {
    state.planned_on = form.elements.planned_on.value;
    state.title = form.elements.title.value;
    state.notes = form.elements.notes.value.trim() === "" ? null : form.elements.notes.value;
    state.discipline = form.elements.discipline.value;
    state.pool_length_m = integer(form.elements.pool_length_m.value) || 25;
  }

`;
