/** The endurance sheet's behaviour: edits, preview, save, delete. */
export const ENDURANCE_SAVE = `  function onChange(event) {
    const field = event.target;
    const name = field.dataset.field;
    if (!name || state === null) return;
    const blockNode = field.closest(".endurance-block");
    const blockIndex = Number(blockNode.dataset.block);
    const block = state.blocks[blockIndex];
    const stepNode = field.closest(".endurance-step");
    if (!stepNode) {
      block.repeat = clamp(integer(field.value) || 1, 1, 30);
      renderBlocks();
      preview();
      return;
    }
    const step = block.steps[Number(stepNode.dataset.step)];
    if (name === "measure") step.measure = field.value;
    else if (name === "role") { step.role = field.value; if (step.role !== "work") step.send_off_s = ""; }
    else if (name === "target_kind") { step.target_kind = field.value; step.target_value = ""; }
    else if (name === "recovery_kind") step.recovery_kind = field.value;
    else step[name] = field.value;
    renderBlocks();
    preview();
  }

  function onClick(event) {
    const button = event.target.closest("[data-action]");
    if (!button || state === null) return;
    const blockNode = button.closest(".endurance-block");
    const blockIndex = Number(blockNode.dataset.block);
    const block = state.blocks[blockIndex];
    const action = button.dataset.action;
    if (action === "block-remove") {
      if (state.blocks.length <= 1) { say("Mindestens ein Block bleibt."); return; }
      state.blocks.splice(blockIndex, 1);
    } else if (action === "block-up" && blockIndex > 0) {
      move(state.blocks, blockIndex, blockIndex - 1);
    } else if (action === "block-down" && blockIndex < state.blocks.length - 1) {
      move(state.blocks, blockIndex, blockIndex + 1);
    } else if (action === "step-add") {
      if (block.steps.length >= 2) return;
      block.steps.push(blankStep("recovery"));
    } else if (action === "step-remove") {
      if (block.steps.length <= 1) { say("Mindestens ein Schritt bleibt."); return; }
      block.steps.splice(Number(button.closest(".endurance-step").dataset.step), 1);
    } else {
      return;
    }
    renderBlocks();
    preview();
  }

  function stepOf(step) {
    const out = { role: step.role };
    if (step.measure === "distance") out.distance_m = integer(step.distance_m);
    else out.duration_s = integer(step.duration_s);
    if (step.role === "recovery" && step.measure === "time") out.recovery_kind = step.recovery_kind || "stationary";
    if (step.send_off_s !== "" && step.send_off_s !== undefined && step.send_off_s !== null) out.send_off_s = integer(step.send_off_s);
    if (step.target_kind !== "") {
      const target = { kind: step.target_kind };
      if (step.target_kind === "pace_km" || step.target_kind === "pace_100m") target.seconds = integer(step.target_value);
      else target.value = integer(step.target_value);
      out.target = target;
    }
    return out;
  }
  function recipe() {
    const out = {
      version: 1,
      discipline: state.discipline,
      blocks: state.blocks.map(function (block) {
        return { repeat: block.repeat, steps: block.steps.map(stepOf) };
      }),
    };
    if (state.discipline === "swim") out.pool_length_m = integer(form.elements.pool_length_m.value) || 25;
    return out;
  }

  function showSummary(summary) {
    const parts = ["Gesamt " + clock(summary.total_s)];
    if (summary.work_s) parts.push("Arbeit " + clock(summary.work_s));
    if (summary.recovery_s) parts.push("Erholung " + clock(summary.recovery_s));
    const frame = summary.warmup_s + summary.cooldown_s;
    if (frame) parts.push("Rahmen " + clock(frame));
    if (summary.work_m !== null) parts.push("Arbeit " + meters(summary.work_m));
    if (summary.total_m !== null) parts.push("Gesamt " + meters(summary.total_m));
    summaryLine.classList.remove("bad");
    summaryLine.textContent = parts.join(" · ");
    totalLine.textContent = clock(summary.total_s);
  }
  function bad(message) {
    lastSummary = null;
    summaryLine.classList.add("bad");
    summaryLine.textContent = message;
  }
  function firstIssue(body) {
    const error = body.error;
    if (!error) return "";
    const issues = error.details && error.details.issues;
    return issues && issues.length ? issues[0].message : error.message;
  }

  function preview() {
    if (state === null) return;
    const mine = ++generation;
    if (timer) clearTimeout(timer);
    timer = setTimeout(function () {
      fetch(ownerPath + "/preview", {
        method: "POST",
        headers: { "Content-Type": "application/json", Accept: "application/json" },
        body: JSON.stringify(recipe()),
      }).then(function (response) {
        return response.json().then(function (body) { return { status: response.status, body: body }; });
      }).then(function (reply) {
        if (mine !== generation) return;
        if (reply.body.ok) { lastSummary = reply.body.summary; showSummary(reply.body.summary); }
        else bad(firstIssue(reply.body) || "Rezept ungültig.");
      }).catch(function () {
        if (mine === generation) bad("Keine Verbindung.");
      });
    }, 250);
  }

  function upsert(plan) {
    const index = data.endurance.findIndex(function (item) { return item.id === plan.id; });
    if (index === -1) data.endurance.push(plan); else data.endurance[index] = plan;
    data.endurance.sort(function (a, b) { return a.planned_on.localeCompare(b.planned_on); });
  }
  function renderList() {
    if (!listElement) return;
    countElement.textContent = String(data.endurance.length);
    listElement.innerHTML = data.endurance.map(function (plan) {
      return '<li><button type="button" class="plan-row' + (state && state.id === plan.id ? " selected" : "") + '" data-endurance-id="' + esc(plan.id) + '" aria-current="' + (state && state.id === plan.id ? "true" : "false") + '"><time class="mono" datetime="' + esc(plan.planned_on) + '">' + esc(shortDay(plan.planned_on)) + '</time><span class="plan-row-title">' + esc(plan.title) + '</span><span class="plan-row-status">' + esc(disciplineLabel(plan.discipline)) + "</span></button></li>";
    }).join("");
  }

  function editStep(step) {
    const target = step.target || {};
    return {
      role: step.role,
      measure: step.distance_m === undefined ? "time" : "distance",
      duration_s: or(step.duration_s, ""),
      distance_m: or(step.distance_m, ""),
      target_kind: or(target.kind, ""),
      target_value: or(target.seconds !== undefined ? target.seconds : target.value, ""),
      recovery_kind: or(step.recovery_kind, "stationary"),
      send_off_s: or(step.send_off_s, ""),
    };
  }
  function load(plan) {
    state = {
      id: plan.id,
      revision: plan.revision,
      planned_on: plan.planned_on,
      title: plan.title,
      notes: plan.notes,
      discipline: plan.discipline,
      pool_length_m: plan.recipe.pool_length_m || 25,
      blocks: plan.recipe.blocks.map(function (block) {
        return { repeat: block.repeat, steps: block.steps.map(editStep) };
      }),
    };
    requestId = newRequestId();
    lastSummary = plan.summary || null;
    start.hidden = true;
    strengthForm.hidden = true;
    form.hidden = false;
    deleteButton.hidden = false;
    say("");
    fill();
    renderBlocks();
    if (lastSummary) showSummary(lastSummary); else preview();
    renderList();
  }

  function save(event) {
    event.preventDefault();
    if (state === null) return;
    syncMeta();
    if (state.title.trim() === "") { say("Titel fehlt."); form.elements.title.focus(); return; }
    const editing = state.id !== null;
    const body = {
      planned_on: state.planned_on,
      title: state.title.trim(),
      notes: state.notes,
      recipe: recipe(),
    };
    if (editing) body.revision = state.revision; else body.client_request_id = requestId;
    fetch(editing ? ownerPath + "/" + encodeURIComponent(state.id) : ownerPath, {
      method: editing ? "PUT" : "POST",
      headers: { "Content-Type": "application/json", Accept: "application/json" },
      body: JSON.stringify(body),
    }).then(function (response) {
      return response.json().then(function (reply) { return { status: response.status, reply: reply }; });
    }).then(function (answer) {
      if (!answer.reply.ok) { say(firstIssue(answer.reply) || "Nicht gespeichert."); return; }
      const plan = answer.reply.plan;
      state.id = plan.id;
      state.revision = plan.revision;
      deleteButton.hidden = false;
      upsert(plan);
      renderList();
      say("Gespeichert.");
      if (plan.summary) { lastSummary = plan.summary; showSummary(plan.summary); }
    }).catch(function () { say("Keine Verbindung."); });
  }

  if (listElement) {
    listElement.addEventListener("click", function (event) {
      const row = event.target.closest("[data-endurance-id]");
      if (!row) return;
      const plan = data.endurance.find(function (item) { return item.id === row.dataset.enduranceId; });
      if (plan) load(plan);
    });
  }
  blocksList.addEventListener("change", onChange);
  blocksList.addEventListener("click", onClick);
  form.elements.discipline.onchange = function () { syncMeta(); fill(); renderBlocks(); preview(); };
  form.elements.pool_length_m.onchange = function () { syncMeta(); preview(); };
  form.elements.planned_on.onchange = syncMeta;
  form.elements.title.onchange = syncMeta;
  form.elements.notes.onchange = syncMeta;
  form.onsubmit = save;
  form.querySelector(".endurance-add-block").onclick = function () {
    if (state === null || state.blocks.length >= 30) return;
    state.blocks.push(blankBlock());
    renderBlocks();
    preview();
  };
  form.querySelector(".endurance-reset").onclick = function () {
    if (state === null) return;
    if (state.id !== null) {
      const plan = data.endurance.find(function (item) { return item.id === state.id; });
      if (plan) load(plan);
      return;
    }
    open(state.discipline, state.planned_on);
  };
  deleteButton.onclick = function () {
    if (state === null || state.id === null || !window.confirm("Ausdauereinheit löschen?")) return;
    fetch(ownerPath + "/" + encodeURIComponent(state.id) + "?revision=" + state.revision, {
      method: "DELETE",
      headers: { Accept: "application/json" },
    }).then(function (response) {
      return response.json().then(function (reply) { return { status: response.status, reply: reply }; });
    }).then(function (answer) {
      if (!answer.reply.ok) { say(firstIssue(answer.reply) || "Nicht gelöscht."); return; }
      data.endurance = data.endurance.filter(function (item) { return item.id !== state.id; });
      state = null;
      form.hidden = true;
      start.hidden = false;
      renderList();
    }).catch(function () { say("Keine Verbindung."); });
  };

  renderList();
})();
`;
