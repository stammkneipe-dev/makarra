import { escapeHtml } from "../http";
import type { ShareResource, ShareEntry } from "../share-types";
import { studio, header, day } from "./trainer-studio";
import { accountPage } from "./account";
import {
  labels,
  back,
  person,
  end,
  type Athlete,
  type Pending,
  type View,
} from "./trainer-activity";

export { detailPage } from "./trainer-activity";

const account = '<a href="/dashboard">Konto</a>';

function areas(resources: readonly ShareResource[]) {
  return (
    '<fieldset style="border:0;padding:0"><legend>Bereiche</legend>' +
    resources
      .map(
        (area) =>
          `<label><input style="width:auto" type="checkbox" checked name="resources" value="${area}"> ${labels[area]}</label>`,
      )
      .join("") +
    "</fieldset>"
  );
}

export function consentPage(
  request: Pending & { readonly display_name: string; readonly email: string },
  code: string,
) {
  return accountPage(
    "Freigabe prüfen",
    `<div class="page-intro"><p class="eyebrow">Traineranfrage</p><h1>Was möchtest du teilen?</h1></div>
 <div class="panel"><h2>${escapeHtml(request.display_name)}</h2><p>${escapeHtml(request.email)}</p>
 ${request.resources.some((area) => area !== "plans") ? "<p>Mit „Training“ oder „Körpergewicht“ kann diese Person deine bisherigen und künftigen Daten nur lesen, nicht ändern.</p>" : ""}
 ${request.resources.includes("plans") ? "<p>Mit „Pläne“ darf diese Person Einheiten für dich anlegen und sehen, ob du sie erledigt hast. Sie darf nur ihre eigenen, noch offenen Einheiten ändern oder löschen. Gestartete und erledigte Trainings bleiben deine. Die Pläne bleiben bei dir.</p>" : ""}
 <p>Du kannst die Freigabe jederzeit unter <a href="/trainer#freigaben">Trainer → Freigaben</a> widerrufen.</p>
 <form method="post" action="/share/request"><input type="hidden" name="code" value="${escapeHtml(code)}">${areas(request.resources)}
 <button class="primary" name="decision" value="accept">Auswahl freigeben</button> <button name="decision" value="decline">Ablehnen</button></form></div>`,
  );
}

export function decisionPage(message: string) {
  return accountPage(message, `<h1>${escapeHtml(message)}</h1>${account} · ${back}`);
}

export function linkPage(url: string) {
  return accountPage(
    "Sportler einladen",
    `<h1>Sportler einladen</h1><div class="panel"><p>Dieser Link wird nur jetzt angezeigt. Er gilt einmal für sieben Tage. Schicke ihn direkt an eine Person.</p>
 ${linkControls(url)}</div>${back}`,
  );
}

export function linkControls(url: string) {
  return `<label>Einladungslink<input readonly id="link" value="${escapeHtml(url)}"></label>
 <button hidden id="copy">Link kopieren</button> <button hidden id="share">Teilen</button><p role="status" id="status"></p>
 <script>
 const link=document.querySelector('#link'), copy=document.querySelector('#copy'), share=document.querySelector('#share');
 copy.hidden=!navigator.clipboard;
 share.hidden=!navigator.share;
 copy.onclick=async()=>{link.select();try{await navigator.clipboard.writeText(link.value);document.querySelector('#status').textContent='Link kopiert.'}catch{document.querySelector('#status').textContent='Bitte markierten Link kopieren.'}};
 share.onclick=()=>navigator.share({url:link.value}).catch(()=>link.select());
 </script>`;
}

export function trainerPage(
  rows: readonly Athlete[],
  pending: readonly Pending[],
  outgoing: readonly View<ShareEntry>[],
) {
  const cards = rows.map((row) => person(row)).join("");

  const links = pending
    .map(
      (item) =>
        `<li class="token-row">${item.resources.map((area) => labels[area]).join(", ")} · bis ${day(item.expires_at)}${end("withdraw/" + encodeURIComponent(item.id), "Link zurückziehen")}</li>`,
    )
    .join("");

  const grants = outgoing
    .map(
      (item) =>
        `<li class="token-row">${escapeHtml(item.display_name)} · ${item.resources.map((area) => labels[area]).join(", ")}${end("outgoing/" + encodeURIComponent(item.user_id), "Freigabe widerrufen")}</li>`,
    )
    .join("");

  const action = '<a class="action primary" href="/trainer/templates/new">+ Neue Vorlage</a>';
  const empty = `<div class="panel outline"><h2>Noch keine Sportler</h2><p>Schick eine Traineranfrage. Sobald jemand zustimmt, siehst du hier die freigegebenen Bereiche.</p></div>`;

  return studio(
    "Trainer",
    `${header("Meine Sportler", "Trainerbereich", action)}
    <div class="account-layout"><section aria-label="Sportler">${cards || empty}
    <section class="panel accent"><h2>Planvorlagen</h2><p>Erstelle einen Plan einmal und teile eine eigene Kopie mit jeder Person. Dafür brauchst du keine Freigabe.</p>
    <a class="action" href="/trainer/templates">Zur Bibliothek →</a></section></section>
    <aside><div class="panel"><h2>Sportler einladen</h2><p class="muted">Fordere nur die Bereiche an, die du brauchst. Die Person entscheidet selbst.</p>
    <form method="post" action="/trainer/requests">${areas(["training", "bodyweight", "plans"])}<button class="primary">Einladungslink erstellen</button></form></div>
    <div class="panel"><h2>Offene Anfragen</h2>${links ? `<ul class="token-list">${links}</ul>` : '<p class="muted">Keine offenen Links.</p>'}</div></aside></div>
    <section id="freigaben" class="panel"><h2>Meine Freigaben</h2>${grants ? `<ul class="token-list">${grants}</ul>` : '<p class="muted">Du teilst noch keine Daten.</p>'}</section>`,
    "athletes",
  );
}
