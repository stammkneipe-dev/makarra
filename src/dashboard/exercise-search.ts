import type { ExerciseMeasure } from "../exercise-types";

/** One catalog exercise as the shared search offers it. */
export interface SearchExercise {
  readonly id: string;
  readonly name: string;
  readonly nameDE: string | null;
  readonly measure: ExerciseMeasure;
}

/** The precomputed index entry embedded in the page; names are already folded. */
export interface SearchEntry {
  readonly id: string;
  readonly name: string;
  readonly haystack: string;
  readonly names: readonly string[];
  readonly measure: ExerciseMeasure;
}

/**
 * The canonical search fold, same as ExerciseSearch.key in the iOS app: lower case, German
 * spelling, then accents and punctuation, then the everyday gym variants. Keep in sync with
 * ios/Makarra/Features/Exercises/ExerciseSearch.swift. The function is embedded into the page
 * as-is, so its body must stay self-contained.
 */
export function exerciseSearchKey(text: string): string {
  const variants = {
    seitenheb: "seitheb",
    klimmzuege: "klimmzug",
    kniebeugen: "kniebeuge",
  } satisfies Record<string, string>;

  const folded = text
    .toLowerCase()
    .replaceAll("ß", "ss")
    .replaceAll("ä", "ae")
    .replaceAll("ö", "oe")
    .replaceAll("ü", "ue")
    .normalize("NFD")
    .replaceAll(/\p{M}/gu, "")
    .replaceAll(/[^\p{L}\p{N}]+/gu, " ");

  let key = folded;

  for (const [variant, canonical] of Object.entries(variants))
    key = key.replaceAll(variant, canonical);

  return key
    .trim()
    .split(/\s+/u)
    .filter((word) => word !== "")
    .join(" ");
}

/**
 * Every word of the folded query must appear in the folded haystack, in any order, or the
 * space-less query matches inside a compound ("bank drücken" vs "Bankdrücken").
 * Self-contained for the page.
 */
export function exerciseSearchMatches(haystack: string, query: string): boolean {
  const words = query.split(" ").filter((word) => word !== "");

  if (words.length === 0) return true;

  return (
    words.every((word) => haystack.includes(word)) ||
    haystack.replaceAll(" ", "").includes(words.join(""))
  );
}

/** The shown German name plus the German and English names, folded for matching. */
export function searchEntry(item: SearchExercise): SearchEntry {
  const shown = item.nameDE ?? item.name;
  const names: string[] = [];

  for (const name of [shown, item.nameDE ?? "", item.name])
    if (name !== "") names.push(exerciseSearchKey(name));

  return { id: item.id, name: shown, haystack: names.join(" "), names, measure: item.measure };
}

/** JSON for a script tag: "<" is escaped so no name can close the tag. */
export function exerciseSearchIndex(items: readonly SearchExercise[]): string {
  return JSON.stringify(items.map((item) => searchEntry(item))).replaceAll("<", "\\u003c");
}

export const EXERCISE_SEARCH_CSS = `
.exercise-search{width:min(560px,96vw);max-height:92dvh;margin:auto;padding:22px 22px 0;border:1px solid var(--line);border-radius:18px;background:var(--surface);color:var(--ink);box-shadow:0 24px 90px #120f0a3b}
.exercise-search::backdrop{background:#211b14a6}
.exercise-search[open]{display:flex;flex-direction:column}
.exercise-search .mono{font:600 12px/1.45 ui-monospace,SFMono-Regular,Menlo,monospace;letter-spacing:.07em;text-transform:uppercase;color:var(--ink2)}
.exercise-search-head{display:flex;align-items:center;justify-content:space-between;gap:12px}
.exercise-search-head .mono{margin:0;color:var(--kraft)}
.exercise-search-label{display:block;margin-top:14px;font-size:15px;font-weight:600}
.exercise-search-input{width:100%;height:50px;margin:8px 0 10px;padding:0 12px;font:inherit;font-size:16px;color:var(--ink);background:var(--paper);border:1px solid var(--line);border-radius:12px}
.exercise-search-count{margin:0 0 4px}
.exercise-search-status{min-height:1.4em;margin:0 0 8px;font-size:14px;color:var(--kraft)}
.exercise-search-results{flex:1;min-height:0;overflow:auto;margin:0 -6px;padding:0 6px}
.exercise-search-result{display:flex;align-items:center;justify-content:space-between;gap:14px;min-height:48px;padding:10px 12px;border-radius:9px;font-weight:600;cursor:pointer}
.exercise-search-result.active{background:var(--soft);color:var(--kraft)}
.exercise-search-result.taken{opacity:.55;cursor:default}
.exercise-search-result small{font-size:12px}
.exercise-search-empty{padding:24px 4px;color:var(--ink2)}
.exercise-search-foot{display:flex;align-items:center;justify-content:space-between;gap:10px;margin-top:10px;padding:12px 0 calc(12px + env(safe-area-inset-bottom));border-top:1px solid var(--line)}
.exercise-search-foot div{display:flex;gap:8px}
@media(max-width:739px){.exercise-search{width:100%;max-width:none;margin:auto 0 0;border-radius:18px 18px 0 0}.exercise-search-foot{flex-wrap:wrap}}
`;

/** One native dialog per page; openExerciseSearch fills it. */
export function exerciseSearchDialog(): string {
  return `<dialog id="exercise-search" class="exercise-search" aria-labelledby="exercise-search-title">
  <div class="exercise-search-head"><p class="mono exercise-search-title" id="exercise-search-title">Übung hinzufügen</p></div>
  <label class="exercise-search-label">Übung suchen
    <input class="exercise-search-input" type="search" role="combobox" aria-expanded="true" aria-controls="exercise-search-results" aria-autocomplete="list" autocomplete="off" spellcheck="false" placeholder="z. B. Rudern, Plank">
  </label>
  <p class="mono exercise-search-count"></p>
  <p class="exercise-search-status" role="status"></p>
  <div class="exercise-search-results" id="exercise-search-results" role="listbox" aria-label="Übungen"></div>
  <div class="exercise-search-foot"><small class="mono">↑ ↓ Auswählen · ↵ Hinzufügen</small><div><button type="button" class="exercise-search-more" hidden>Mehr anzeigen</button><button type="button" class="exercise-search-done">Fertig</button></div></div>
</dialog>`;
}

/**
 * The shared dialog behavior. The fold and match functions are embedded from their TypeScript
 * source, so the page runs exactly the code the unit tests cover.
 */
export const EXERCISE_SEARCH_SCRIPT = `
window.exerciseSearchKey = ${exerciseSearchKey.toString()};
window.exerciseSearchMatches = ${exerciseSearchMatches.toString()};
window.openExerciseSearch = function (options) {
  const dialog = document.querySelector(options.dialog || "#exercise-search");
  if (!dialog) return;
  const input = dialog.querySelector(".exercise-search-input");
  const results = dialog.querySelector(".exercise-search-results");
  const count = dialog.querySelector(".exercise-search-count");
  const status = dialog.querySelector(".exercise-search-status");
  const more = dialog.querySelector(".exercise-search-more");
  const title = dialog.querySelector(".exercise-search-title");
  const catalog = options.catalog || [];
  const taken = options.taken || {};
  const context = options.context || "";
  const pick = options.onPick;
  const opener = document.activeElement;
  let shown = 8;
  let active = 0;
  let ranked = [];

  function escapeText(text) {
    return String(text).replace(/[&<>"]/g, function (character) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[character];
    });
  }
  function rank() {
    const query = exerciseSearchKey(input.value);
    const list = [];
    catalog.forEach(function (item, order) {
      if (!exerciseSearchMatches(item.haystack, query)) return;
      let score = 2;
      if (query) {
        if (item.names.indexOf(query) >= 0) score = 0;
        else if (item.names.some(function (name) { return name.indexOf(query) === 0; })) score = 1;
      }
      list.push({ item: item, order: order, score: score });
    });
    list.sort(function (a, b) { return a.score - b.score || a.order - b.order; });
    return list.map(function (entry) { return entry.item; });
  }
  function render() {
    ranked = rank();
    const hits = ranked.slice(0, shown);
    if (active >= hits.length) active = Math.max(0, hits.length - 1);
    results.innerHTML = hits.length === 0
      ? '<div class="exercise-search-empty"><p>Keine Übung gefunden. Suche kürzen.</p><button type="button" class="exercise-search-clear">Suche leeren</button></div>'
      : hits.map(function (item, index) {
          const blocked = taken[item.id];
          return '<div class="exercise-search-result' + (index === active ? " active" : "") + (blocked ? " taken" : "") + '" role="option" id="exercise-search-option-' + index + '" aria-selected="' + (index === active) + '"' + (blocked ? ' aria-disabled="true"' : "") + ' data-index="' + index + '"><span>' + escapeText(item.name) + '</span>' + (blocked ? '<small class="mono">Schon in ' + escapeText(blocked) + '</small>' : '<span class="mono" aria-hidden="true">' + (index === active ? "↵" : "＋") + '</span>') + '</div>';
        }).join("");
    more.hidden = ranked.length <= shown;
    count.textContent = ranked.length + " Treffer" + (context ? " · " + context : "");
    if (hits.length === 0) input.removeAttribute("aria-activedescendant");
    else input.setAttribute("aria-activedescendant", "exercise-search-option-" + active);
  }
  function choose(item) {
    if (!item || taken[item.id]) return;
    const message = pick ? pick(item) : "";
    status.textContent = message || "";
    if (options.mode === "replace") { dialog.close(); return; }
    input.value = "";
    active = 0;
    render();
    input.focus();
  }
  function move(step) {
    const hits = ranked.slice(0, shown);
    if (hits.length === 0) return;
    active = (active + step + hits.length) % hits.length;
    render();
  }
  title.textContent = options.title || "Übung hinzufügen";
  input.value = "";
  active = 0;
  shown = 8;
  status.textContent = "";
  input.oninput = function () { active = 0; render(); };
  input.onkeydown = function (event) {
    if (event.key === "ArrowDown" || event.key === "ArrowUp") { event.preventDefault(); move(event.key === "ArrowDown" ? 1 : -1); }
    else if (event.key === "Enter") { event.preventDefault(); choose(ranked.slice(0, shown)[active]); }
  };
  results.onclick = function (event) {
    const target = event.target instanceof Element ? event.target : null;
    if (target === null) return;
    if (target.closest(".exercise-search-clear")) { input.value = ""; render(); input.focus(); return; }
    const row = target.closest(".exercise-search-result");
    if (row) choose(ranked[Number(row.dataset.index)]);
  };
  more.onclick = function () { shown += 8; render(); };
  dialog.querySelectorAll(".exercise-search-done").forEach(function (button) { button.onclick = function () { dialog.close(); }; });
  dialog.onclose = function () {
    if (opener && opener.focus) opener.focus();
    if (options.onClose) options.onClose();
  };
  if (!dialog.open) dialog.showModal();
  input.focus();
  render();
};
`;
