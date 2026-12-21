import { escapeHtml } from "../http";
import type { CatalogItem, SavedTemplate } from "../trainer-template-schemas";
import { header, studio } from "./trainer-studio";
import {
  EXERCISE_SEARCH_CSS,
  exerciseSearchDialog,
  exerciseSearchIndex,
  EXERCISE_SEARCH_SCRIPT,
} from "./exercise-search";

const ROOT = "/trainer/templates";

const editorCss = `
.studio .fields{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px}
.studio .fields label,.studio .targets label{font-size:14px;min-width:0}
.studio .targets{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:10px}
.studio .targets input{padding:10px 6px;font-size:16px}
.studio .target{border-top:1px solid var(--line);padding:16px 0 0}
.studio .pick{display:grid;grid-template-columns:minmax(0,1fr) auto;align-items:end;gap:8px}
.studio .pick-field{display:grid;gap:6px;min-width:0}
.studio .pick-label{font-size:14px;font-weight:600}
.studio .pick-exercise{min-height:44px;text-align:left;justify-content:flex-start;overflow-wrap:anywhere}
.studio .shared-hint{font-size:13px;color:var(--mark);margin:6px 0 0}
.studio .editor-footer{display:flex;justify-content:space-between;align-items:center;gap:10px;flex-wrap:wrap}
.studio button:disabled{opacity:.55;cursor:default}
.studio .editor input,.studio .editor textarea{font-size:16px}
@media(min-width:760px){.studio .editor{display:grid;align-items:start;gap:22px;grid-template-columns:1fr 1.65fr}.studio .editor aside{position:sticky;top:14px}}
`;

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
      <div class="pick-field"><span class="pick-label">Kraftübung</span><button type="button" class="pick-exercise">Übung wählen …</button><input type="hidden" data-field="exercise_id"></div>
      <button type="button" class="remove" aria-label="Übung entfernen">✕</button>
    </div>
    <p class="shared-hint" hidden></p>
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
const catalog=JSON.parse(document.querySelector('#catalog').textContent);
const byId=new Map(catalog.map(item=>[item.id,item]));
const field=(root,key)=>root.querySelector('[data-field='+key+']');
const clone=id=>document.querySelector(id).content.firstElementChild.cloneNode(true);
function dayLetter(day){return day.querySelector('.stamp').textContent}
function dayOf(letter){return Array.from(days.children).find(day=>dayLetter(day)===letter)}
function refresh(){
  Array.from(days.children).forEach((day,i)=>{
    day.querySelector('.stamp').textContent=String.fromCharCode(65+i);
    day.querySelector('.remove-day').hidden=days.children.length===1;
    const exercises=day.querySelectorAll('.target');
    day.querySelector('.add').disabled=exercises.length>=20;
    exercises.forEach(row=>row.querySelector('.remove').disabled=exercises.length===1);
  });
  document.querySelector('#add-day').disabled=days.children.length>=7;
  refreshHints();
}
function refreshHints(){
  Array.from(days.children).forEach(day=>{
    day.querySelectorAll('.target').forEach(row=>{
      const id=field(row,'exercise_id').value;
      const others=[];
      if(id) Array.from(days.children).forEach(other=>{
        if(other===day)return;
        Array.from(other.querySelectorAll('.target')).forEach(otherRow=>{
          if(field(otherRow,'exercise_id').value===id) others.push(dayLetter(other));
        });
      });
      const hint=row.querySelector('.shared-hint');
      hint.hidden=!id||others.length===0;
      hint.textContent=others.length===0?'':'Gilt auch für '+others.join(', ')+'.';
    });
  });
}
function chooseExercise(row,item,letter){
  field(row,'exercise_id').value=item.id;
  row.querySelector('.pick-exercise').textContent=item.name;
  if(letter) row.querySelector('.shared-hint').textContent='';
  refreshHints();
}
function pick(row,day){
  const current=field(row,'exercise_id').value;
  const taken={};
  day.querySelectorAll('.target').forEach(other=>{
    const id=field(other,'exercise_id').value;
    if(id&&id!==current) taken[id]=dayLetter(day);
  });
  openExerciseSearch({
    catalog:catalog,
    title:'Übung wählen',
    context:'Einheit '+dayLetter(day),
    taken:taken,
    onPick:item=>{chooseExercise(row,item);return item.name+' gewählt'},
  });
}
function addExercise(day,values={sets:3,reps:8,rest_seconds:90}){
  const row=clone('#exercise');
  for(const [key,value] of Object.entries(values)){
    if(key==='exercise_id'){const item=byId.get(value);if(item)chooseExercise(row,item);}
    else field(row,key).value=value??'';
  }
  row.querySelector('.pick-exercise').onclick=()=>pick(row,day);
  row.querySelector('.remove').onclick=()=>{row.remove();refresh()};
  day.querySelector('.exercises').appendChild(row);
  return row;
}
function addDay(values={}){
  const day=clone('#day');
  field(day,'title').value=values.title??'';
  day.querySelector('.add').onclick=()=>field(addExercise(day),'exercise_id').focus();
  day.querySelector('.remove-day').onclick=()=>{day.remove();refresh()};
  days.appendChild(day);
  (values.exercises??[]).forEach(exercise=>addExercise(day,exercise));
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
      const button=row.querySelector('.pick-exercise');
      const exercise_id=field(row,'exercise_id').value;
      if(!exercise_id) return fail(button,'Wähle eine Übung aus dem Katalog.');
      if(workout.exercises.some(e=>e.exercise_id===exercise_id))return fail(button,'Diese Übung ist bereits in der Einheit.');
      const number=key=>field(row,key).valueAsNumber;
      const target={exercise_id,sets:number('sets'),reps:number('reps'),rest_seconds:number('rest_seconds'),suggested_weight_kg:number('suggested_weight_kg')};
      if(targets.has(exercise_id)&&targets.get(exercise_id)!==JSON.stringify(target))return fail(button,'Wähle für diese Übung in allen Einheiten dieselben Zielwerte.');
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

  const searchCatalog = catalog.map((item) => ({
    id: item.id,
    name: item.name_en,
    nameDE: item.name_de,
    measure: "reps" as const,
  }));

  return studio(
    title,
    `<style>${editorCss}${EXERCISE_SEARCH_CSS}</style>${header(title, "Private Planvorlage")}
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
  ${exerciseSearchDialog()}
  <script id="catalog" type="application/json">${exerciseSearchIndex(searchCatalog)}</script>
  <script>${EXERCISE_SEARCH_SCRIPT}\n${script}</script>${blocks}`,
    "templates",
  );
}
