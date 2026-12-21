/** The endurance sheet's markup: target options, step fields, blocks. */
export const ENDURANCE_RENDER = `  function roleOptions(role) {
    return [["warmup", "Aufwärmen"], ["work", "Arbeit"], ["recovery", "Erholung"], ["cooldown", "Auslaufen"]].map(function (pair) {
      return '<option value="' + pair[0] + '"' + (pair[0] === role ? " selected" : "") + ">" + pair[1] + "</option>";
    }).join("");
  }
  function targetKinds() {
    if (state.discipline === "run") return [["", "Kein Ziel"], ["pace_km", "Pace (s/km)"], ["hr_zone", "HF-Zone"], ["rpe", "RPE"]];
    if (state.discipline === "swim") return [["", "Kein Ziel"], ["pace_100m", "Pace (s/100 m)"], ["hr_zone", "HF-Zone"], ["rpe", "RPE"]];
    return [["", "Kein Ziel"], ["ftp_pct", "FTP (%)"], ["hr_zone", "HF-Zone"], ["rpe", "RPE"]];
  }
  function targetOptions(kind) {
    return targetKinds().map(function (pair) {
      return '<option value="' + pair[0] + '"' + (pair[0] === kind ? " selected" : "") + ">" + pair[1] + "</option>";
    }).join("");
  }
  function targetLabel(kind) {
    if (kind === "pace_km") return "Sekunden je km";
    if (kind === "pace_100m") return "Sekunden je 100 m";
    if (kind === "ftp_pct") return "Prozent FTP";
    if (kind === "hr_zone") return "Zone 1-5";
    return "RPE 1-10";
  }
  function targetMax(kind) {
    return kind === "ftp_pct" ? 300 : kind === "hr_zone" ? 5 : kind === "rpe" ? 10 : 3600;
  }
  function numberField(label, field, value, min, max) {
    return "<label>" + label + '<input type="number" inputmode="numeric" min="' + min + '" max="' + max + '" data-field="' + field + '" value="' + esc(or(value, "")) + '"></label>';
  }

  function stepFields(step) {
    let html = "";
    if (step.measure === "time") html += numberField("Sekunden", "duration_s", step.duration_s, 1, 36000);
    else html += numberField("Meter", "distance_m", step.distance_m, 1, 100000);
    html += '<label>Ziel<select data-field="target_kind">' + targetOptions(step.target_kind) + "</select></label>";
    if (step.target_kind !== "") html += numberField(targetLabel(step.target_kind), "target_value", step.target_value, 1, targetMax(step.target_kind));
    if (step.role === "recovery" && step.measure === "time") {
      html += '<label>Pause<select data-field="recovery_kind"><option value="stationary"' + (step.recovery_kind === "active" ? "" : " selected") + '>Stehend</option><option value="active"' + (step.recovery_kind === "active" ? " selected" : "") + ">Aktiv</option></select></label>";
    }
    if (state.discipline === "swim" && step.role === "work") html += numberField("Abgang (s, optional)", "send_off_s", step.send_off_s, 1, 36000);
    return html;
  }

  function stepHtml(step, blockIndex, stepIndex) {
    return '<li class="endurance-step" data-step="' + stepIndex + '"><div class="endurance-step-head"><select data-field="role" aria-label="Rolle">' + roleOptions(step.role) + "</select>"
      + '<span class="endurance-measure"><label><input type="radio" name="measure-' + blockIndex + "-" + stepIndex + '" data-field="measure" value="time"' + (step.measure === "time" ? " checked" : "") + "> Zeit</label>"
      + '<label><input type="radio" name="measure-' + blockIndex + "-" + stepIndex + '" data-field="measure" value="distance"' + (step.measure === "distance" ? " checked" : "") + "> Distanz</label></span>"
      + '<span class="endurance-grow"></span><button type="button" class="endurance-icon" data-action="step-remove" title="Schritt entfernen" aria-label="Schritt entfernen">×</button></div>'
      + '<div class="endurance-step-fields">' + stepFields(step) + "</div></li>";
  }

  function blockHtml(block, blockIndex) {
    return '<li class="endurance-block" data-block="' + blockIndex + '"><div class="endurance-block-head"><strong>Block ' + (blockIndex + 1) + "</strong>"
      + '<label>Wdhl. <input type="number" inputmode="numeric" min="1" max="30" data-field="repeat" value="' + block.repeat + '"></label>'
      + '<span class="endurance-grow"></span>'
      + '<button type="button" class="endurance-icon" data-action="block-up"' + (blockIndex === 0 ? " disabled" : "") + ' title="Nach oben" aria-label="Block nach oben">↑</button>'
      + '<button type="button" class="endurance-icon" data-action="block-down"' + (blockIndex === state.blocks.length - 1 ? " disabled" : "") + ' title="Nach unten" aria-label="Block nach unten">↓</button>'
      + '<button type="button" class="endurance-icon" data-action="block-remove" title="Block entfernen" aria-label="Block entfernen">×</button></div>'
      + '<ol class="endurance-steps">' + block.steps.map(function (step, stepIndex) { return stepHtml(step, blockIndex, stepIndex); }).join("") + "</ol>"
      + '<button type="button" class="endurance-icon endurance-add-step" data-action="step-add"' + (block.steps.length >= 2 ? " disabled" : "") + ">+ Schritt</button></li>";
  }

  function renderBlocks() {
    blocksList.innerHTML = state.blocks.map(blockHtml).join("");
    totalLine.textContent = clock(lastSummary === null ? 0 : lastSummary.total_s);
  }

  function move(items, from, to) {
    const item = items.splice(from, 1)[0];
    items.splice(to, 0, item);
  }

`;
