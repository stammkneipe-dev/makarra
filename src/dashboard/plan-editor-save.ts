/** Validation, the explicit JSON save, and the page wiring. */
export const PLAN_EDITOR_SAVE = `  function formTitle() { return form.elements.title.value.trim(); }
  function formDate() { return form.elements.planned_on.value; }
  function formNotes() { const text = form.elements.notes.value; return text.trim() === "" ? null : text; }
  function validDate(value) {
    const parts = String(value).split("-");
    if (parts.length !== 3) return false;
    const date = new Date(value + "T00:00:00Z");
    return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === value;
  }
  function isoWeek(value) {
    const date = new Date(value + "T00:00:00Z");
    const weekday = (date.getUTCDay() + 6) % 7;
    date.setUTCDate(date.getUTCDate() - weekday + 3);
    const first = new Date(Date.UTC(date.getUTCFullYear(), 0, 4));
    const offset = (first.getUTCDay() + 6) % 7;
    first.setUTCDate(first.getUTCDate() - offset + 3);
    return date.getUTCFullYear() + "-" + Math.round((date.getTime() - first.getTime()) / 604800000);
  }
  function validate() {
    const problems = [];
    const title = formTitle();
    if (title === "") problems.push({ field: form.elements.title, message: "Gib der Einheit einen Titel." });
    else if (title.length > 120) problems.push({ field: form.elements.title, message: "Titel: höchstens 120 Zeichen." });
    const date = formDate();
    if (!validDate(date)) problems.push({ field: form.elements.planned_on, message: "Gib ein gültiges Datum an." });
    else if (draft.id !== null && date !== draft.planned_on && date < today) problems.push({ field: form.elements.planned_on, message: "Termin frühestens heute." });
    else if (draft.id !== null && date !== draft.planned_on && isoWeek(date) !== isoWeek(draft.planned_on)) problems.push({ field: form.elements.planned_on, message: "Termin bleibt in derselben Woche." });
    if (form.elements.notes.value.length > 2000) problems.push({ field: form.elements.notes, message: "Notiz: höchstens 2000 Zeichen." });
    if (draft.exercises.length < 1) problems.push({ field: form.querySelector(".plan-add"), message: "Füge mindestens eine Übung hinzu." });
    if (draft.exercises.length > 30) problems.push({ field: form.querySelector(".plan-add"), message: "Höchstens 30 Übungen." });
    draft.exercises.forEach(function (exercise, index) {
      const number = index + 1;
      const row = rows.querySelector('[data-key="' + exercise.key + '"]');
      const effortFields = row ? row.querySelectorAll('[data-set-field="effort"]') : [];
      const weightFields = row ? row.querySelectorAll('[data-set-field="weight_kg"]') : [];
      const restFields = row ? row.querySelectorAll('[data-set-field="rest_seconds"]') : [];
      if (exercise.locked) return;
      if (exercise.sets.length < 1 || exercise.sets.length > 20) problems.push({ field: row && row.querySelector('[data-field="sets"]'), message: "Übung " + number + ": 1 bis 20 Sätze." });
      exercise.sets.forEach(function (set, setIndex) {
        const label = "Übung " + number + " · Satz " + (setIndex + 1) + ": ";
        const fallback = row && row.querySelector(".per-set-toggle");
        if (exercise.measure === "time") {
          if (set.duration_s === null || set.duration_s < 1 || set.duration_s > 36000) problems.push({ field: effortFields[setIndex] || fallback, message: label + "Zeit zwischen 1 und 36000 Sekunden." });
        } else if (set.reps === null || !Number.isInteger(set.reps) || set.reps < 1 || set.reps > 100) {
          problems.push({ field: effortFields[setIndex] || fallback, message: label + "Wiederholungen zwischen 1 und 100." });
        }
        if (set.weight_kg !== null && (set.weight_kg < 0 || set.weight_kg > 500)) problems.push({ field: weightFields[setIndex] || fallback, message: label + "Gewicht zwischen 0 und 500 kg." });
        if (set.rest_seconds === null || !Number.isInteger(set.rest_seconds) || set.rest_seconds < 0 || set.rest_seconds > 900) problems.push({ field: restFields[setIndex] || fallback, message: label + "Pause zwischen 0 und 900 Sekunden." });
      });
    });
    return problems;
  }
  function showProblems(problems) {
    form.querySelectorAll(".plan-field-error").forEach(function (node) { node.remove(); });
    form.querySelectorAll("[aria-invalid]").forEach(function (node) { node.removeAttribute("aria-invalid"); node.removeAttribute("aria-describedby"); });
    problems.slice(0, 8).forEach(function (problem, index) {
      if (!problem.field) return;
      const id = "plan-error-" + index;
      problem.field.setAttribute("aria-invalid", "true");
      problem.field.setAttribute("aria-describedby", id);
      const node = document.createElement("p");
      node.className = "plan-field-error";
      node.id = id;
      node.textContent = problem.message;
      problem.field.insertAdjacentElement("afterend", node);
    });
    if (problems.length > 0) {
      setStatus(problems[0].message);
      if (problems[0].field && problems[0].field.focus) problems[0].field.focus();
    }
  }
  function payloadSet(set) {
    const out = { reps: set.reps, rest_seconds: set.rest_seconds };
    if (set.weight_kg !== null) out.weight_kg = set.weight_kg;
    if (set.duration_s !== null) out.duration_s = set.duration_s;
    if (set.distance_m !== null) out.distance_m = set.distance_m;
    if (set.level !== null) out.level = set.level;
    return out;
  }
  function payload() {
    const exercises = draft.exercises.map(function (exercise) {
      const out = { exercise_id: exercise.exercise_id, sets: exercise.sets.map(payloadSet) };
      if (exercise.notes !== null) out.notes = exercise.notes;
      if (exercise.superset !== null) out.superset = exercise.superset;
      if (exercise.warmup_sets.length > 0) out.warmup_sets = exercise.warmup_sets.map(payloadSet);
      return out;
    });
    const body = { title: formTitle(), planned_on: formDate(), notes: formNotes() };
    if (!draft.exercises.some(function (exercise) { return exercise.locked; })) body.exercises = exercises;
    if (draft.id === null) {
      body.client_request_id = requestId;
      if (body.notes === null) delete body.notes;
      return body;
    }
    body.expected_updated_at = draft.expected_updated_at;
    return body;
  }
  function setSaving(flag) {
    saveButton.textContent = flag ? "Speichern…" : "Speichern";
    form.setAttribute("aria-busy", flag ? "true" : "false");
  }
  async function save(event) {
    event.preventDefault();
    if (saving || readOnly() || draft === null) return;
    const problems = validate();
    showProblems(problems);
    if (problems.length > 0) return;
    saving = true;
    setSaving(true);
    try {
      const response = await fetch(form.action, {
        method: "POST",
        headers: { Accept: "application/json", "Content-Type": "application/x-www-form-urlencoded" },
        body: new URLSearchParams({ definition: JSON.stringify(payload()) }).toString(),
      });
      const type = response.headers.get("content-type") || "";
      if (!type.includes("application/json")) { setStatus("Antwort nicht verstanden. Entwurf bleibt erhalten."); return; }
      const result = await response.json();
      if (response.ok && result.ok && result.plan) {
        const plan = result.plan;
        draft.id = plan.id;
        draft.planned_on = plan.planned_on;
        draft.title = plan.title;
        draft.notes = plan.notes;
        draft.status = plan.status;
        draft.started_at = plan.started_at;
        draft.expected_updated_at = plan.updated_at;
        const index = plans.findIndex(function (item) { return item.id === plan.id; });
        const stored = { id: plan.id, planned_on: plan.planned_on, title: plan.title, notes: plan.notes, status: plan.status, updated_at: plan.updated_at, started_at: plan.started_at, exercises: structuredClone(draft.exercises) };
        if (index >= 0) plans[index] = stored; else plans.push(stored);
        renderList();
        renderEditor();
        dirty = false;
        undo = null;
        setStatus("Für " + ownerName + " gespeichert.");
      } else {
        const error = result.error || {};
        if (response.status === 409) {
          setStatus("Einheit wurde geändert oder gestartet.");
          reloadButton.hidden = false;
        } else if (response.status === 403 || response.status === 404) {
          lost = true;
          renderEditor();
          setStatus("Kein Zugriff mehr auf diese Einheit.");
        } else {
          setStatus(error.message || "Speichern fehlgeschlagen (" + response.status + ").");
        }
      }
    } catch (error) {
      setStatus("Netzwerkfehler. Entwurf bleibt erhalten.");
    } finally {
      saving = false;
      setSaving(false);
    }
  }  function askDiscard() {
    discardDialog.showModal();
    return new Promise(function (resolve) {
      function finish(value) {
        discardDialog.removeEventListener("click", onClick);
        discardDialog.close();
        resolve(value);
      }
      function onClick(event) {
        const target = event.target instanceof Element ? event.target : null;
        if (target === null) return;
        if (target.closest("[data-discard]")) finish(true);
        else if (target.closest("[data-keep]")) finish(false);
      }
      discardDialog.addEventListener("click", onClick);
      discardDialog.addEventListener("cancel", function () { finish(false); }, { once: true });
    });
  }
  function confirmDiscard() { return dirty ? askDiscard() : Promise.resolve(true); }
  async function openPlan(id) {
    if (saving || lost) return;
    const plan = plans.find(function (item) { return item.id === id; });
    if (!plan) return;
    const proceed = await confirmDiscard();
    if (!proceed) return;
    draft = draftFrom(plan);
    lost = false;
    undo = null;
    renderAll();
    dirty = false;
    if (window.matchMedia("(max-width:739px)").matches) picker.open = false;
  }
  async function newDraft() {
    if (saving || lost) return;
    const proceed = await confirmDiscard();
    if (!proceed) return;
    if (dirty) {
      dirty = false;
      const saved = plans.find(function (item) { return item.id === draft.id; });
      draft = saved ? draftFrom(saved) : null;
      if (draft) renderAll();
    }
    showStart();
    start.elements.day.focus();
  }
  async function resetDraft() {
    if (saving || lost) return;
    if (draft.id === null) return newDraft();
    if (dirty) {
      const proceed = await askDiscard();
      if (!proceed) return;
    }
    const plan = plans.find(function (item) { return item.id === draft.id; });
    if (!plan) return;
    draft = draftFrom(plan);
    lost = false;
    undo = null;
    renderAll();
    dirty = false;
  }
  function deletePlan() {
    if (saving || draft.id === null || readOnly()) return;
    if (!window.confirm("Einheit „" + draft.title + "“ vom " + longDay(draft.planned_on) + " löschen?")) return;
    const deleteForm = root.querySelector(".plan-delete-form");
    deleteForm.action = ownerPath + "/" + encodeURIComponent(draft.id) + "/delete";
    deleteForm.submit();
  }
  function renderAll() {
    start.hidden = true;
    form.hidden = false;
    setStatus("");
    showProblems([]);
    renderList();
    renderEditor();
  }
  function init() {
    const active = plans.filter(function (plan) { return plan.status === "planned" && plan.planned_on >= today; }).sort(function (a, b) { return a.planned_on.localeCompare(b.planned_on); });
    const archived = plans.slice().sort(function (a, b) { return b.planned_on.localeCompare(a.planned_on); });
    const initial = active[0] || archived[0] || null;
    if (initial) { draft = draftFrom(initial); renderAll(); }
    else showStart();
    dirty = false;
    const desktop = window.matchMedia("(min-width:740px)");
    picker.open = desktop.matches;
    desktop.onchange = function () { picker.open = desktop.matches; };
    form.onsubmit = save;
    form.addEventListener("input", function () { dirty = true; });
    form.addEventListener("click", function (event) {
      const target = event.target instanceof Element ? event.target : null;
      if (target === null) return;
      if (target.closest(".plan-add")) { event.preventDefault(); openSearch("add"); }
      else if (target.closest(".plan-undo")) undoRemove();
    });
    root.addEventListener("click", function (event) {
      const target = event.target instanceof Element ? event.target : null;
      if (target === null) return;
      const row = target.closest(".plan-row");
      if (row) { openPlan(row.dataset.planId); return; }
      if (target.closest(".plan-new")) { event.preventDefault(); newDraft(); }
    });
    root.querySelector(".plan-reset").onclick = resetDraft;
    deleteButton.onclick = deletePlan;
    reloadButton.onclick = function () { window.location.reload(); };
    document.addEventListener("keydown", function (event) {
      if (form.hidden || event.key !== "/" || event.defaultPrevented) return;
      const target = event.target instanceof Element ? event.target : null;
      if (target === null) return;
      if (target.closest("input, textarea, select, [contenteditable]")) return;
      if (document.querySelector("#exercise-search[open]")) return;
      event.preventDefault();
      openSearch("add");
    });
  }
  init();
})();`;
