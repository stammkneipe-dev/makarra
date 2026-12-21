/** Renders the sheet: fields, exercise rows and per-set rows. */
export const PLAN_EDITOR_RENDER = `  function renderEditor() {
    const locked = readOnly();
    form.action = draft.id ? ownerPath + "/" + encodeURIComponent(draft.id) : ownerPath;
    form.querySelector(".plan-kicker").textContent = draft.id === null ? "Neue Einheit" : statusLabel(draft.status);
    form.querySelector(".plan-head h3").textContent = draft.title || "Neue Einheit";
    form.elements.title.value = draft.title;
    form.elements.planned_on.value = draft.planned_on;
    form.elements.notes.value = draft.notes || "";
    form.elements.title.disabled = locked;
    form.elements.planned_on.disabled = locked;
    form.elements.notes.disabled = locked;
    deleteButton.hidden = locked || draft.id === null;
    form.querySelector(".plan-reason").textContent =
      lost ? "Kein Zugriff mehr auf diese Einheit."
      : draft.started_at !== null ? "Diese Einheit wurde gestartet. Sie lässt sich nicht mehr ändern."
      : draft.status === "done" ? "Diese Einheit ist erledigt und nur noch lesbar."
      : draft.status === "skipped" ? "Diese Einheit wurde übersprungen und ist nur noch lesbar."
      : "";
    saveButton.disabled = locked || saving;
    reloadButton.hidden = true;
    form.querySelectorAll(".plan-add").forEach(function (button) { button.disabled = locked; });
    renderExercises();
  }
  function renderExercises() {
    rows.innerHTML = "";
    draft.exercises.forEach(function (exercise, index) { rows.appendChild(exerciseNode(exercise, index)); });
    sumLine.textContent = String(sum());
    const hint = form.querySelector(".plan-hint");
    hint.innerHTML = draft.exercises.length === 0
      ? '<button type="button" class="plan-add">Erste Übung hinzufügen</button>'
      : 'Weiterbauen: <button type="button" class="plan-add">+ Übung</button>';
    if (readOnly()) hint.querySelectorAll(".plan-add").forEach(function (button) { button.disabled = true; });
  }
  function exerciseNode(exercise, index) {
    const locked = exercise.locked || readOnly();
    const node = rowTemplate.content.firstElementChild.cloneNode(true);
    node.dataset.key = String(exercise.key);
    node.querySelector(".exercise-number").textContent = String(index + 1).padStart(2, "0");
    node.querySelector(".exercise-name").textContent = exercise.name;
    const meta = [];
    if (exercise.superset !== null) meta.push("Supersatz " + exercise.superset);
    if (exercise.perSet) meta.push("Sätze einzeln");
    if (exercise.locked) meta.push("nicht darstellbar");
    node.querySelector(".exercise-meta").textContent = meta.join(" · ");
    const fields = node.querySelector(".exercise-fields");
    fields.hidden = exercise.perSet;
    const first = exercise.sets[0];
    const equal = allEqual(exercise.sets);
    const time = exercise.measure === "time";
    const setsInput = fields.querySelector('[data-field="sets"]');
    setsInput.value = String(exercise.sets.length);
    setsInput.disabled = locked;
    setsInput.onchange = function () {
      const wanted = clamp(integer(setsInput.value) || exercise.sets.length, 1, 20);
      resizeSets(exercise, wanted);
      renderExercises();
      setStatus(positionAnnouncement(exercise));
    };
    const effortInput = fields.querySelector('[data-field="effort"]');
    const effortLabel = fields.querySelector(".effort-label");
    effortLabel.firstChild.nodeValue = time ? "Zeit (s)" : "Wdh.";
    effortInput.value = equal ? String(time ? first.duration_s : first.reps) : "";
    effortInput.placeholder = equal ? "" : "gemischt";
    effortInput.disabled = locked;
    effortInput.onchange = function () {
      const value = integer(effortInput.value);
      exercise.sets.forEach(function (set) {
        if (time) { set.duration_s = value; set.reps = 1; } else { set.reps = value; set.duration_s = null; }
      });
      renderExercises();
    };
    const weightInput = fields.querySelector('[data-field="weight_kg"]');
    weightInput.value = equal && first.weight_kg !== null ? String(first.weight_kg) : "";
    weightInput.placeholder = equal ? "" : "gemischt";
    weightInput.disabled = locked;
    weightInput.onchange = function () {
      const value = numberValue(weightInput.value);
      exercise.sets.forEach(function (set) { set.weight_kg = value; });
      renderExercises();
    };
    const restInput = fields.querySelector('[data-field="rest_seconds"]');
    restInput.value = equal ? String(first.rest_seconds) : "";
    restInput.placeholder = equal ? "" : "gemischt";
    restInput.disabled = locked;
    restInput.onchange = function () {
      const value = integer(restInput.value);
      exercise.sets.forEach(function (set) { set.rest_seconds = value; });
      renderExercises();
    };
    const toggle = node.querySelector(".per-set-toggle");
    toggle.textContent = exercise.perSet ? "Sätze zusammenfassen" : "Sätze einzeln";
    toggle.disabled = locked;
    toggle.onclick = function () {
      if (!exercise.perSet) exercise.perSet = true;
      else if (allEqual(exercise.sets)) exercise.perSet = false;
      else { setStatus("Sätze sind unterschiedlich. Passe sie einzeln an."); return; }
      renderExercises();
    };
    const perSet = node.querySelector(".per-set-rows");
    perSet.hidden = !exercise.perSet;
    if (exercise.perSet) {
      exercise.sets.forEach(function (set, setIndex) { perSet.appendChild(setNode(exercise, setIndex, locked)); });
      const add = document.createElement("button");
      add.type = "button";
      add.className = "plan-add-set";
      add.textContent = "+ Satz";
      add.disabled = locked || exercise.sets.length >= 20;
      add.onclick = function () {
        if (exercise.sets.length >= 20) return;
        exercise.sets.push(copySet(exercise.sets[exercise.sets.length - 1]));
        renderExercises();
      };
      perSet.appendChild(add);
    }
    const warmup = node.querySelector(".warmup");
    if (exercise.warmup_sets.length > 0) {
      warmup.hidden = false;
      warmup.querySelector("summary").textContent = "Aufwärmsätze (" + exercise.warmup_sets.length + ")";
      warmup.querySelector(".warmup-rows").textContent = exercise.warmup_sets.map(function (set) {
        return (time ? set.duration_s + " s" : set.reps + " Wdh.") + (set.weight_kg === null ? "" : " · " + set.weight_kg + " kg");
      }).join(" · ");
    }
    const note = node.querySelector(".exercise-note textarea");
    note.value = exercise.notes || "";
    note.disabled = locked;
    note.oninput = function () { exercise.notes = note.value.trim() === "" ? null : note.value; };
    node.querySelector('[data-action="up"]').disabled = locked || index === 0;
    node.querySelector('[data-action="down"]').disabled = locked || index === draft.exercises.length - 1;
    node.querySelectorAll("[data-action]").forEach(function (button) {
      button.onclick = function () { menuAction(exercise, button.dataset.action); };
      if (locked) button.disabled = true;
    });
    return node;
  }`;
