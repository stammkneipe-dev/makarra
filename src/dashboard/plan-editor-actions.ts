/** Exercise mutations: sets, superset moves, exchange, search, undo. */
export const PLAN_EDITOR_ACTIONS = `  function setNode(exercise, setIndex, locked) {
    const set = exercise.sets[setIndex];
    const node = setTemplate.content.firstElementChild.cloneNode(true);
    const time = exercise.measure === "time";
    node.querySelector(".set-number").textContent = String(setIndex + 1);
    const effortLabel = node.querySelector(".set-effort-label");
    effortLabel.firstChild.nodeValue = time ? "Zeit (s)" : "Wdh.";
    const effort = node.querySelector('[data-set-field="effort"]');
    effort.value = String(time ? set.duration_s : set.reps);
    effort.disabled = locked;
    effort.onchange = function () {
      const value = integer(effort.value);
      if (time) { set.duration_s = value; set.reps = 1; } else { set.reps = value; }
      sumLine.textContent = String(sum());
    };
    const weight = node.querySelector('[data-set-field="weight_kg"]');
    weight.value = set.weight_kg === null ? "" : String(set.weight_kg);
    weight.disabled = locked;
    weight.onchange = function () { set.weight_kg = numberValue(weight.value); };
    const rest = node.querySelector('[data-set-field="rest_seconds"]');
    rest.value = String(set.rest_seconds);
    rest.disabled = locked;
    rest.onchange = function () { set.rest_seconds = integer(rest.value); };
    const copy = node.querySelector('[data-set-action="copy"]');
    copy.disabled = locked || exercise.sets.length >= 20;
    copy.onclick = function () { exercise.sets.splice(setIndex + 1, 0, copySet(set)); renderExercises(); };
    const remove = node.querySelector('[data-set-action="remove"]');
    remove.disabled = locked || exercise.sets.length <= 1;
    remove.onclick = function () {
      if (exercise.sets.length <= 1) { setStatus("Mindestens ein Satz bleibt."); return; }
      exercise.sets.splice(setIndex, 1);
      renderExercises();
    };
    return node;
  }
  function resizeSets(exercise, wanted) {
    while (exercise.sets.length < wanted) exercise.sets.push(copySet(exercise.sets[exercise.sets.length - 1]));
    exercise.sets.length = wanted;
  }
  function positionAnnouncement(exercise) {
    return "Position " + (draft.exercises.indexOf(exercise) + 1) + " von " + draft.exercises.length + " · " + sum() + " Arbeitssätze";
  }
  function menuAction(exercise, action) {
    if (readOnly() || exercise.locked) return;
    const index = draft.exercises.indexOf(exercise);
    if (action === "up" || action === "down") {
      move(exercise, action === "up" ? -1 : 1);
    } else if (action === "replace") {
      openSearch("replace", exercise);
    } else if (action === "duplicate") {
      const copy = Object.assign({}, exercise, { key: nextKey++, sets: exercise.sets.map(copySet), warmup_sets: exercise.warmup_sets.map(copySet) });
      draft.exercises.splice(index + 1, 0, copy);
      renderExercises();
      setStatus("Übung dupliziert · " + positionAnnouncement(copy));
    } else if (action === "remove") {
      undo = { exercise: exercise, index: index };
      draft.exercises.splice(index, 1);
      renderExercises();
      setStatus("Übung entfernt", true);
    }
  }
  function move(exercise, direction) {
    const items = draft.exercises;
    const index = items.indexOf(exercise);
    let start = index;
    let end = index;
    if (exercise.superset !== null) {
      while (start > 0 && items[start - 1].superset === exercise.superset) start--;
      while (end < items.length - 1 && items[end + 1].superset === exercise.superset) end++;
    }
    const target = direction < 0 ? start - 1 : end + 1;
    if (target < 0 || target >= items.length) return;
    if (items[target].superset !== null && items[target].superset === exercise.superset) {
      setStatus("Supersatz bleibt zusammen.");
      return;
    }
    const block = items.splice(start, end - start + 1);
    items.splice.apply(items, [direction < 0 ? start - 1 : start + 1, 0].concat(block));
    renderExercises();
    setStatus(positionAnnouncement(exercise));
  }
  function undoRemove() {
    if (!undo) return;
    const removed = undo;
    undo = null;
    draft.exercises.splice(Math.min(removed.index, draft.exercises.length), 0, removed.exercise);
    renderExercises();
    setStatus("Übung wiederhergestellt · " + positionAnnouncement(removed.exercise));
  }
  function exchange(exercise, item) {
    if (item.measure !== exercise.measure && !window.confirm("Messart ändern? Die Sätze werden zurückgesetzt.")) return;
    if (item.measure !== exercise.measure) exercise.sets = [1, 2, 3].map(function () { return defaultSet(item.measure); });
    exercise.exercise_id = item.id;
    exercise.name = item.name;
    exercise.measure = item.measure;
    exercise.perSet = false;
    renderExercises();
    setStatus(item.name + " eingesetzt · " + positionAnnouncement(exercise));
  }
  function openSearch(mode, exercise) {
    if (readOnly()) return;
    window.openExerciseSearch({
      catalog: catalog,
      title: mode === "replace" ? "Übung austauschen" : "Übung hinzufügen",
      context: draft.title || "",
      mode: mode === "replace" ? "replace" : "add",
      onPick: function (item) {
        if (mode === "replace") { exchange(exercise, item); return ""; }
        draft.exercises.push(makeExercise(item));
        renderExercises();
        const added = rows.lastElementChild;
        if (added) added.scrollIntoView({ block: "nearest" });
        return item.name + " hinzugefügt · " + draft.exercises.length + " Übungen";
      },
    });
  }`;
