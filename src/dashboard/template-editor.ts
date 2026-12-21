import { escapeHtml } from "../http";
import type { CatalogItem, SavedTemplate } from "../trainer-template-schemas";
import { header, studio } from "./trainer-studio";

const ROOT = "/trainer/templates";

const editorCss = `
.studio .fields{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px}
.studio .fields label,.studio .targets label{font-size:14px;min-width:0}
.studio .targets{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:10px}
.studio .targets input{padding:10px 6px;font-size:16px}
.studio .target{border-top:1px solid var(--line);padding:16px 0 0}
.studio .pick{display:grid;grid-template-columns:minmax(0,1fr) auto;align-items:end;gap:8px}
.studio .pick button{margin-bottom:16px;padding:12px}
.studio .editor-footer{display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap}
.studio button:disabled{opacity:.55;cursor:default}
.studio .editor input,.studio .editor textarea{font-size:16px}
@media(min-width:760px){.studio .editor{display:grid;align-items:start;gap:22px;grid-template-columns:1fr 1.65fr}.studio .editor aside{position:sticky;top:14px}}
`;

function options(catalog: readonly CatalogItem[]) {
  const seen = new Set<string>();

  return catalog
    .map(({ name, id }) => {
      const label = seen.has(name) ? name + " (" + id + ")" : name;
      seen.add(label);

      return `<option value="${escapeHtml(label)}" data-id="${escapeHtml(id)}"></option>`;
    })
    .join("");
}

const blocks = `
<template id="day">
  <section class="panel day">
    <div class="spread"><strong class="stamp"></strong><button type="button" class="remove-day">Einheit entfernen</button></div>
    <label>Name der Einheit<input data-field="title" required maxlength="120"></label>
    <div class="exercises"></div>
    <button type="button" class="add">+ Übung</button>
  </section>
</template>
<template id="exercise">
  <div class="target">
    <div class="pick">
      <label>Kraftübung<input data-field="exercise_id" list="catalog" autocomplete="off" placeholder="Übung suchen …" required></label>
      <button type="button" class="remove" aria-label="Übung entfernen">✕</button>
    </div>
    <div class="targets">
      <label>Sätze<input data-field="sets" type="number" min="1" max="20" required></label>
      <label>Wdh.<input data-field="reps" type="number" min="1" max="100" required></label>
      <label>kg<input data-field="suggested_weight_kg" type="number" min="0" max="500" step="any"></label>
      <label>Pause (s)<input data-field="rest_seconds" type="number" min="0" max="900" required></label>
    </div>
  </div>
</template>`;

const script = `
const form=document.querySelector('.editor'), days=document.querySelector('#days');
const data=document.querySelector('[name=definition]');
const catalog=Array.from(document.querySelector('#catalog').options);
const byName=new Map(catalog.map(o=>[o.value,o.dataset.id]));
const byId=new Map(catalog.map(o=>[o.dataset.id,o.value]));
const field=(root,key)=>root.querySelector('[data-field='+key+']');
const clone=id=>document.querySelector(id).content.firstElementChild.cloneNode(true);
function refresh(){
  Array.from(days.children).forEach((day,i)=>{
    day.querySelector('.stamp').textContent=String.fromCharCode(65+i);
    day.querySelector('.remove-day').hidden=days.children.length===1;
    const exercises=day.querySelectorAll('.target');
    day.querySelector('.add').disabled=exercises.length>=20;
    exercises.forEach(row=>row.querySelector('.remove').disabled=exercises.length===1);
  });
  document.querySelector('#add-day').disabled=days.children.length>=7;
}
function addExercise(day, values={sets:3,reps:8,rest_seconds:90}){
  const row=clone('#exercise');
  for(const [key,value] of Object.entries(values)){
    field(row,key).value=key==='exercise_id'?(byId.get(value)??''):(value??'');
  }
  row.querySelector('.remove').onclick=()=>{row.remove();refresh()};
  day.querySelector('.exercises').append(row);
  refresh();
  return row;
}
function addDay(values){
  const day=clone('#day');
  field(day,'title').value=values?.title??('Einheit '+String.fromCharCode(65+days.children.length));
  days.append(day);
  for(const target of values?.exercises??[undefined]) addExercise(day,target);
  day.querySelector('.remove-day').onclick=()=>{day.remove();refresh()};
  day.querySelector('.add').onclick=()=>field(addExercise(day),'exercise_id').focus();
  return day;
}
document.querySelector('#add-day').onclick=()=>field(addDay(),'title').focus();
for(const day of JSON.parse(data.value)) addDay(day);
form.oninput=()=>form.querySelectorAll(':invalid').forEach(el=>el.setCustomValidity?.(''));
function fail(input,message){
  input.setCustomValidity(message);
  input.reportValidity();
}
form.onsubmit=event=>{
  event.preventDefault();
  const plan={title:form.elements.plan.value.trim(),description:form.elements.description.value.trim()||null,
    weeks:form.elements.weeks.valueAsNumber,sessions_per_week:form.elements.frequency.valueAsNumber,workouts:[]};
  if(!plan.title) return fail(form.elements.plan,'Gib deiner Vorlage einen Namen.');
  if(plan.weeks*plan.sessions_per_week<days.children.length) return fail(form.elements.weeks,'Plane mindestens einen Termin je Einheit ein.');
  const targets=new Map();
  for(const day of days.children){
    const workout={title:field(day,'title').value.trim(),exercises:[]};
    if(!workout.title) return fail(field(day,'title'),'Gib der Einheit einen Namen.');
    for(const row of day.querySelectorAll('.target')){
      const input=field(row,'exercise_id');
      const exercise_id=byName.get(input.value);
      if(!exercise_id) return fail(input,'Wähle eine Übung aus dem Katalog.');
      if(workout.exercises.some(e=>e.exercise_id===exercise_id))return fail(input,'Diese Übung ist bereits in der Einheit.');
      const number=key=>field(row,key).valueAsNumber;
      const target={exercise_id,sets:number('sets'),reps:number('reps'),rest_seconds:number('rest_seconds'),suggested_weight_kg:number('suggested_weight_kg')};
      if(targets.has(exercise_id)&&targets.get(exercise_id)!==JSON.stringify(target))return fail(input,'Wähle für diese Übung in allen Einheiten dieselben Zielwerte.');
      targets.set(exercise_id,JSON.stringify(target));
      workout.exercises.push(target);
    }
    plan.workouts.push(workout);
  }
  data.value=JSON.stringify(plan);
  form.submit();
};`;

export function templateEditor(catalog: readonly CatalogItem[], row?: SavedTemplate) {
  const plan = row?.definition;
  const path = row ? ROOT + "/" + row.id : ROOT;
  const title = row ? "Vorlage bearbeiten" : "Neue Vorlage";
  const workouts = plan?.workouts ?? [{ title: "Einheit A" }, { title: "Einheit B" }];

  return studio(
    title,
    `<style>${editorCss}</style>${header(title, "Private Planvorlage")}
  <noscript>Zum Bearbeiten brauchst du JavaScript.</noscript>
  <form class="editor" method="post" action="${path}">
  <aside class="panel">
    <h2>Rahmen</h2>
    <label>Planname<input name="plan" required maxlength="120" placeholder="z. B. Kraftbasis A/B" value="${escapeHtml(plan?.title ?? "")}"></label>
    <div class="fields">
    <label>Wochen<input name="weeks" type="number" min="1" max="26" required value="${plan?.weeks ?? 8}"></label>
    <label>Pro Woche<input name="frequency" type="number" min="1" max="7" required value="${plan?.sessions_per_week ?? 3}"></label>
    </div>
    <label>Hinweise für alle<textarea name="description" rows="3" maxlength="2000">${escapeHtml(plan?.description ?? "")}</textarea></label>
    <p class="muted">Die Einheiten wechseln sich ab. Für dieselbe Übung gelten immer dieselben Zielwerte. Lass kg frei, wenn du kein Startgewicht vorgeben möchtest.</p>
    <input type="hidden" name="definition" value="${escapeHtml(JSON.stringify(workouts))}">
  </aside>
  <div><div id="days"></div><button type="button" id="add-day">+ Einheit</button>
  <div class="editor-footer panel" style="margin-top:20px"><a href="${path}">Abbrechen</a><button class="primary">Vorlage speichern</button></div></div>
  </form>
  <datalist id="catalog">${options(catalog)}</datalist>${blocks}<script>${script}</script>`,
    "templates",
  );
}
