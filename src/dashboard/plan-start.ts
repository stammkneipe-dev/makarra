export function startSheet(today: string, initial: boolean): string {
  return `<form class="plan-start plan-sheet"${initial ? "" : " hidden"}>
  <div class="plan-head"><div><p class="plan-kicker mono">Trainingsplanung</p><h3>Neue Einheit</h3></div>
  <label>Trainingstag<input name="day" type="date" min="${today}" value="${today}" required></label></div>
  <fieldset class="start-discipline"><legend>Disziplin</legend>
  <div><label><input type="radio" name="discipline" value="strength" checked>Kraft</label></div>
  <div><label><input type="radio" name="discipline" value="run">Laufen</label></div>
  <div><label><input type="radio" name="discipline" value="bike">Rad</label></div>
  <div><label><input type="radio" name="discipline" value="swim">Schwimmen</label></div>
  </fieldset>
  <fieldset class="start-source"><legend>Wie möchtest du starten?</legend>
  <div><label><input type="radio" name="source" value="blank" checked>Leer beginnen</label>
  <small>Übungen selbst zusammenstellen</small></div>
  <div><label><input type="radio" name="source" value="template">Aus einer Planvorlage</label>
  <select name="workout" aria-label="Einheit aus deiner Planvorlage"></select></div>
  <div><label><input type="radio" name="source" value="previous">Eigene Einheit kopieren</label>
  <select name="previous" aria-label="Von dir für diese Person geplante Einheit"></select></div>
  </fieldset><div class="start-actions"><button type="button" class="start-back">Abbrechen</button>
  <button type="submit" class="primary plan-open">Entwurf öffnen →</button></div></form>`;
}

export const START_STYLES = `
.plan-start .plan-head{align-items:center}
.plan-start .plan-head label{margin:0}
.plan-start input[type=date]{display:block;margin:4px 0 0;min-height:44px}
.studio .plan-start fieldset{margin:20px 0;padding:0;border:0;min-width:0}
.plan-start legend{padding:0 0 10px;font-weight:650}
.plan-start fieldset>div{border-top:1px solid var(--line);padding:10px 12px 14px;border-left:3px solid transparent}
.plan-start fieldset>div:has(input:checked){background:var(--soft);border-left-color:var(--kraft)}
.plan-start fieldset label{display:flex;align-items:center;gap:12px;margin:0;min-height:44px;font-size:17px;cursor:pointer}
.plan-start input[type=radio]{accent-color:var(--fill);width:18px;height:18px;flex-shrink:0;margin:0}
.plan-start small{display:block;margin-left:30px}
.studio .plan-start select{margin:0 0 0 30px;width:calc(100% - 30px);font-size:16px;min-height:44px;padding:8px}
.plan-start fieldset>div:has(:disabled) label{color:var(--ink2);cursor:default}
.start-actions{display:flex;justify-content:flex-end;gap:8px;flex-wrap:wrap}
@media(max-width:540px){.plan-start .plan-head label{width:100%}.plan-start fieldset label{font-size:15px}.studio .plan-start select{width:100%;margin:0}.plan-start .start-back{padding-inline:6px}}
`;

export const START_SCRIPT = `
  const start = main.querySelector(".plan-start");
  const items = new Map(catalog.map(function (item) { return [item.id, item]; }));
  const workouts = data.workouts.filter(function (workout) {
    return workout.exercises.every(function (target) { return items.has(target.exercise_id); });
  });
  function populate(select, options, mode, empty) {
    select.replaceChildren(...options);
    select.disabled = options.length === 0;
    if (select.disabled) select.add(new Option(empty, ""));
    const radio = start.querySelector('[value="' + mode + '"]');
    radio.disabled = select.disabled;
    select.onclick = select.onchange = function () { radio.checked = true; };
  }
  function showStart() {
    start.reset();
    root.querySelectorAll(".plan-row.selected").forEach(function (row) { row.classList.remove("selected"); row.setAttribute("aria-current", "false"); });
    populate(start.elements.workout, workouts.map(function (workout, index) {
      return new Option(workout.template + " · " + workout.title, String(index));
    }), "template", "Keine passende Vorlage");
    const previous = plans.filter(function (plan) {
      return plan.exercises.length && plan.exercises.length <= 30 && plan.exercises.every(function (ex) {
        return items.has(ex.exercise_id) && ex.sets.length && ex.sets.length <= 20 && ex.warmup_sets.length <= 10;
      });
    }).sort(function (a,b) { return b.planned_on.localeCompare(a.planned_on); });
    populate(start.elements.previous, previous.map(function (plan) {
      return new Option(longDay(plan.planned_on) + " · " + plan.title, plan.id);
    }), "previous", "Keine passende Einheit");
    start.querySelector(".start-back").hidden = !draft || draft.id === null;
    syncDiscipline();
    root.querySelector(".plan-new").hidden = true;
    form.hidden = true;
    start.hidden = false;
    if (window.matchMedia("(max-width:739px)").matches) picker.open = false;
  }
  function templateExercise(target) {
    const exercise = makeExercise(items.get(target.exercise_id));
    exercise.sets = Array.from({ length: target.sets }, function () {
      return { ...defaultSet("reps"), reps: target.reps, weight_kg: target.suggested_weight_kg, rest_seconds: target.rest_seconds };
    });
    return exercise;
  }
  function begin(event) {
    event.preventDefault();
    const fields = start.elements;
    if (fields.discipline.value !== "strength") {
      window.openEnduranceEditor(fields.discipline.value, fields.day.value);
      return;
    }
    const next = blankDraft();
    next.planned_on = fields.day.value;
    if (fields.source.value === "template") {
      const workout = workouts[Number(fields.workout.value)];
      next.title = workout.title;
      next.exercises = workout.exercises.map(templateExercise);
    } else if (fields.source.value === "previous") {
      const plan = plans.find(function (item) { return item.id === fields.previous.value; });
      next.title = plan.title;
      next.exercises = draftFrom(plan).exercises;
    }
    draft = next;
    requestId = newRequestId();
    undo = null;
    dirty = next.exercises.length > 0;
    renderAll();
    form.elements.title.focus();
  }
  function syncDiscipline() {
    const discipline = start.elements.discipline.value;
    start.querySelector(".start-source").hidden = discipline !== "strength";
    start.querySelector(".plan-open").textContent = discipline === "strength" ? "Entwurf öffnen →" : "Ausdauer planen →";
  }
  start.onsubmit = begin;
  start.elements.discipline.forEach(function (radio) {
    radio.onchange = syncDiscipline;
  });
  start.querySelector(".start-back").onclick = function () {
    start.hidden = true;
    form.hidden = false;
    renderList();
    form.elements.title.focus();
  };
`;
