import { escapeHtml } from "../http";

import type { PlanStatus } from "../types";

interface Item {
  readonly id: string;
  readonly title: string;
  readonly planned_on: string;
  readonly status: PlanStatus;
}

interface Choice {
  readonly id: string;
  readonly name: string;
  readonly name_de: string | null;
}

function fields(title: string, date: string) {
  return `<label>Titel<input name="title" maxlength="120" required value="${escapeHtml(title)}"></label><label>Trainingstag<input name="planned_on" type="date" required value="${escapeHtml(date)}"></label>`;
}

export function plansPanel(owner: string, plans: readonly Item[], choices: readonly Choice[]) {
  const path = "/trainer/" + encodeURIComponent(owner) + "/plans";

  const options = choices
    .map(
      (item) =>
        `<option value="${escapeHtml(item.id)}">${escapeHtml(item.name_de ?? item.name)}</option>`,
    )
    .join("");

  const items = plans.map((item) => {
    if (item.status !== "planned")
      return `<p class="panel">${escapeHtml(item.planned_on)} · ${escapeHtml(item.title)} · ${item.status === "done" ? "Erledigt" : "Übersprungen"}</p>`;

    const action = path + "/" + encodeURIComponent(item.id);

    return `<details class="panel"><summary>${escapeHtml(item.planned_on)} · ${escapeHtml(item.title)}</summary><form method="post" action="${action}">${fields(item.title, item.planned_on)}<button>Änderungen speichern</button></form><form method="post" action="${action}/delete"><button class="danger">Plan löschen</button></form></details>`;
  });

  return `<h2>Deine Trainingspläne</h2>${items.join("")}<details class="panel"><summary>Plan erstellen</summary><form method="post" action="${path}">${fields("", "")}<label>Kraftübung<select style="max-width:100%" required name="exercise_id">${options}</select></label>
 <label>Sätze<input type="number" name="sets" min="1" max="20" required value="3"></label><label>Wiederholungen<input type="number" name="reps" min="1" required value="8"></label><label>Gewicht (kg)<input type="number" name="weight" min="0" step="any" value="0" required></label><button>Plan erstellen</button></form></details>`;
}
