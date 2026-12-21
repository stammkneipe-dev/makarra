import { escapeHtml } from "../http";
import { accountPage } from "./account";

const styles = `
.studio{--mark:var(--kraft);overflow-wrap:anywhere;padding-top:16px}
.studio h1{font-size:clamp(32px,5vw,48px);letter-spacing:-.045em;line-height:1.04;margin:10px 0 16px}
.studio h2,.studio h3{line-height:1.22;letter-spacing:-.025em}
.studio h2{margin:0 0 12px;font-size:23px}
.studio>h2,.studio section+h2,.studio .panel+h2{margin:26px 0 16px}
.studio p{margin:6px 0 12px}.studio a{text-underline-offset:4px}
.studio .eyebrow{color:var(--mark);letter-spacing:.13em;font-size:12px}
.studio .tabs{display:flex;gap:24px;border-bottom:1px solid var(--line);margin:0 0 28px}
.studio .tabs a{padding:10px 0 12px;text-decoration:none;color:var(--ink2);font-weight:600;font-size:16px}
.studio .tabs [aria-current]{color:var(--mark);box-shadow:0 3px var(--mark)}
.studio .spread,.studio .lineup{display:flex;gap:12px;align-items:center;flex-wrap:wrap}
.studio .spread{justify-content:space-between;margin-bottom:16px}
.studio .spread>*{min-width:0}.studio .spread h2,.studio .lineup *{margin:0}
.studio .muted,.studio small{font-size:15px;color:var(--ink2)}
.studio .lineup small{display:block;margin-top:4px}
.studio .stamp{display:inline-grid;place-items:center;min-width:44px;height:44px;background:var(--soft);color:var(--mark);border-radius:14px;font-weight:750;font-size:19px}
.studio .chip{display:inline-block;border:1px solid var(--line);border-radius:20px;padding:4px 10px;font-size:13px;font-weight:600;color:var(--ink2);margin:3px 4px 3px 0}
.studio .facts{display:grid;grid-template-columns:repeat(auto-fit,minmax(112px,1fr));gap:14px 8px;margin:14px 0}
.studio .accent .facts{margin:0}.studio .facts dt{font-size:13px;color:var(--ink2)}
.studio .facts dd{font-weight:650;font-size:17px;font-variant-numeric:tabular-nums;margin:2px 0 0}
.studio section[aria-label="Sportler"]{padding:0;border:0}
.studio .panel>.lineup:first-child{margin-bottom:14px}
.studio .panel{padding:clamp(16px,3vw,24px);margin-bottom:16px}
.studio .accent{background:var(--soft);border:0}
.studio .outline{border:1px dashed var(--line);background:transparent}
.studio .row{padding:14px 0;display:flex;align-items:center;gap:12px;justify-content:space-between;border-top:1px solid var(--line);font-size:16px}
.studio .row:last-child{padding-bottom:0}.studio .row strong,.studio .row small{display:block}
.studio .row strong{font-variant-numeric:tabular-nums}
.studio .row>div:last-child{text-align:right;flex-shrink:0}
.studio summary{font-weight:600;cursor:pointer}.studio details[open] summary{margin-bottom:18px}
.studio fieldset{margin:16px 0}.studio input[type=checkbox]{accent-color:var(--fill);width:18px;height:18px;vertical-align:middle}
.studio .stack{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,290px),1fr));gap:16px;margin-bottom:16px}
.studio .stack .panel{margin:0}.studio .stack article{display:flex;flex-direction:column;align-items:start}
.studio .stack .action{margin-top:auto}.studio .stack h2 a,.studio .person a{color:var(--ink);text-decoration:none}
.studio .stack h2 a:hover,.studio .person a:hover{text-decoration:underline}
.studio .letter{display:block;font-size:13px;font-weight:700;letter-spacing:.05em;color:var(--mark);margin-bottom:10px}
.studio .person .stamp{border-radius:50%}.studio .person p{font-size:15px;color:var(--ink2)}
.studio .person h2{font-size:21px}.studio .person .spread{margin-bottom:10px}
.studio .account-layout>*{min-width:0}.studio .account-layout>aside{position:sticky;top:12px}
.studio .action:hover,.studio button:hover{border-color:var(--mark)}
.studio select{padding:12px;border-radius:12px;border:1px solid var(--line);background:var(--paper);font:inherit;color:var(--ink);width:100%;margin:8px 0}
.studio .rotation{display:flex;gap:5px;margin:12px 0 18px;flex-wrap:wrap}
.studio .rotation span{padding:5px 10px;border-radius:8px;background:var(--paper);font-size:14px;font-weight:700}
.studio .rotation span:nth-child(odd){background:var(--soft);color:var(--mark)}
@media(max-width:759px){header.wrap{padding:12px 20px}header.wrap nav{font-size:14px;gap:12px}.studio .account-layout{gap:4px}.studio .account-layout>aside{position:static}.studio .tabs{gap:18px}.studio .tabs a{font-size:15px}.studio .row{font-size:15px}.studio .row small{font-size:14px}.studio .spread{gap:8px}}
`;

export function day(iso: string) {
  const date = iso.slice(0, 10);

  return `<time datetime="${escapeHtml(date)}">${escapeHtml(date.split("-").toReversed().join("."))}</time>`;
}

export function studio(title: string, content: string, tab: "athletes" | "templates" | "preview") {
  const tabs = `<nav class="tabs" aria-label="Trainerbereich">
    <a href="/trainer"${tab === "athletes" ? ' aria-current="page"' : ""}>Sportler</a>
    <a href="/trainer/templates"${tab === "templates" ? ' aria-current="page"' : ""}>Planvorlagen</a>
    <a href="/trainer#freigaben">Freigaben</a>
  </nav>`;

  return accountPage(
    title + " – Makarra",
    `<div class="studio">${tab === "preview" ? "" : tabs}${content}</div>`,
    "trainer",
  ).replace("</head>", `<style>${styles}</style></head>`);
}

export function header(title: string, label: string, action = "") {
  return `<div class="spread"><div><p class="eyebrow">${escapeHtml(label)}</p><h1>${escapeHtml(title)}</h1></div>${action}</div>`;
}
