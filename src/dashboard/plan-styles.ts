/** The athlete plan workspace: paper and ink, one-pixel rules, rust for the chosen row. */
export const PLANS_CSS = `
.plans{--mark:var(--kraft);margin:26px 0 8px}
.plan-actions-spacer{display:none}
.plans .mono{font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:12px;font-weight:600;letter-spacing:.06em;text-transform:uppercase}
.plans-head{display:flex;align-items:end;justify-content:space-between;gap:14px;flex-wrap:wrap;margin-bottom:14px}
.plans-head h2{margin:2px 0 0;font-size:26px;letter-spacing:-.03em}
.plans-layout{display:grid;gap:18px;align-items:start}
.plans-aside{min-width:0}
.plan-picker{margin:0}
.plan-picker>summary{display:none}
.plan-list,.plan-archive ol{list-style:none;margin:0;padding:0}
.plan-row{display:grid;grid-template-columns:minmax(0,1fr) auto;gap:2px 10px;width:100%;padding:10px 12px;border:0;border-left:4px solid transparent;border-radius:0 10px 10px 0;background:none;color:var(--ink);text-align:left;font:inherit;cursor:pointer}
.plan-row time{grid-row:span 2;align-self:center;color:var(--ink2)}
.plan-row-title{font-weight:650;overflow-wrap:anywhere}
.plan-row-status{font-size:13px;color:var(--ink2)}
.plan-row:hover{background:var(--soft)}
.plan-row.selected{border-left-color:var(--kraft);background:var(--soft)}
.plan-row.selected .plan-row-status{color:var(--kraft)}
.plan-archive{margin-top:14px;border-top:1px solid var(--line);padding-top:8px}
.plan-archive summary{display:flex;justify-content:space-between;gap:8px;cursor:pointer;padding:6px 0;color:var(--ink2)}
.plan-new{border:1px dashed var(--line);background:none;color:var(--kraft);min-height:44px;padding:0 14px;border-radius:12px;font:600 15px/1.3 -apple-system,BlinkMacSystemFont,sans-serif;cursor:pointer}
.plan-main{min-width:0}
.plan-sheet{border:1px solid var(--line);border-radius:18px;background:var(--surface);padding:clamp(14px,3vw,24px)}
.plan-sheet h3{margin:0;font-size:24px;letter-spacing:-.03em;overflow-wrap:anywhere}
.plan-kicker{margin:0;color:var(--kraft)}
.plan-head{display:flex;justify-content:space-between;align-items:start;gap:12px;flex-wrap:wrap}
.plan-meta{display:grid;grid-template-columns:minmax(0,1fr) 190px;gap:14px;margin:18px 0 4px}
.plan-meta label{min-width:0}
.plan-meta textarea{min-height:44px;resize:vertical}
.plan-field-error{margin:4px 0 0;font-size:13px;color:var(--danger)}
.plan-reason{background:var(--soft);border-radius:12px;padding:12px 14px;font-size:15px;margin:12px 0}
.plan-reason:empty{display:none}
.exercise-bar{display:flex;align-items:center;justify-content:space-between;gap:10px;margin:22px 0 8px;border-bottom:1px solid var(--line);padding-bottom:8px}
.exercise-bar p{margin:0;color:var(--ink2)}
.exercise-bar button{border:0;background:none;color:var(--kraft);font:650 15px/1.3 -apple-system,BlinkMacSystemFont,sans-serif;cursor:pointer;min-height:44px}
.exercise-rows{list-style:none;margin:0;padding:0}
.exercise-row{border-bottom:1px solid var(--line);padding:14px 0}
.exercise-head{display:grid;grid-template-columns:auto minmax(0,1fr) auto auto;align-items:center;gap:8px}
.exercise-number{color:var(--ink2)}
.exercise-name{overflow-wrap:anywhere;line-height:1.25}
.exercise-meta{color:var(--ink2);grid-column:2}
.exercise-menu{position:relative}
.exercise-menu>summary{list-style:none;min-width:44px;min-height:44px;display:grid;place-items:center;border-radius:10px;cursor:pointer;font-size:20px}
.exercise-menu>summary::-webkit-details-marker{display:none}
.exercise-menu[open]>summary{background:var(--soft);color:var(--kraft)}
.menu-body{display:grid;position:absolute;right:0;z-index:3;min-width:190px;padding:6px;border:1px solid var(--line);border-radius:12px;background:var(--surface);box-shadow:0 14px 40px #120f0a2e}
.menu-body button{border:0;background:none;text-align:left;padding:10px 12px;border-radius:8px;font:inherit;cursor:pointer;min-height:44px}
.menu-body button:hover{background:var(--soft)}
.menu-body button:disabled{opacity:.5;cursor:default}
.exercise-fields{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:8px;margin-top:10px}
.exercise-fields label{font-size:13px;text-align:center;min-width:0}
.exercise-fields input{text-align:center;margin:4px 0 0;padding:10px 4px}
.per-set-toggle{border:0;background:none;color:var(--kraft);font-size:14px;font-weight:650;padding:0;margin-top:8px;min-height:44px;cursor:pointer}
.per-set-rows{display:grid;gap:6px;margin-top:6px}
.set-row{display:grid;grid-template-columns:26px repeat(3,minmax(0,1fr)) auto auto;gap:6px;align-items:end}
.set-row .mono{color:var(--ink2);padding-bottom:12px;text-align:center}
.set-row label{font-size:12px;text-align:center;min-width:0}
.set-row input{margin:2px 0 0;padding:8px 4px;text-align:center}
.set-row button{border:0;background:none;min-width:44px;min-height:44px;cursor:pointer;color:var(--ink2)}
.warmup{margin-top:8px;font-size:13px;color:var(--ink2)}
.warmup summary{cursor:pointer;min-height:44px;display:flex;align-items:center}
.exercise-note{margin-top:6px}
.exercise-note summary{font-size:13px;color:var(--ink2);cursor:pointer;min-height:44px;display:flex;align-items:center}
.exercise-note textarea{width:100%;margin-top:2px}
.plan-hint{color:var(--ink2);margin:10px 0}
.plan-hint button{border:0;background:none;color:var(--kraft);font:inherit;font-weight:650;cursor:pointer;min-height:44px}
.plan-actions{display:flex;align-items:center;justify-content:flex-end;gap:10px;flex-wrap:wrap;margin-top:18px;border-top:1px solid var(--line);padding-top:14px}
.plan-actions .plan-status{margin-right:auto;font-size:14px;color:var(--kraft);min-height:1.4em}
.plan-actions .plan-status:empty{display:none}
.plan-actions button{min-height:44px}
.plan-delete{color:var(--danger);border-color:var(--line);background:none}
.plan-empty{padding:26px;border:1px dashed var(--line);border-radius:16px;color:var(--ink2)}
.plan-empty h3{color:var(--ink);margin:0 0 6px}
.plan-discard-confirm{border:1px solid var(--line);border-radius:14px;padding:18px;background:var(--surface);color:var(--ink)}
.plan-discard-confirm::backdrop{background:#211b14a6}
.plan-discard-confirm div{display:flex;gap:8px;flex-wrap:wrap;margin-top:14px}
@media(min-width:740px){.plans-layout{grid-template-columns:260px minmax(0,1fr)}}
@media(max-width:739px){
.plans{--plan-bar:72px}
html{scroll-padding-bottom:calc(var(--plan-bar) + 16px)}
.plans-aside{position:sticky;top:0;z-index:2;background:var(--paper);padding:4px 0}
.plan-picker>summary{display:flex;justify-content:space-between;gap:10px;align-items:center;min-height:44px;cursor:pointer;border:1px solid var(--line);border-radius:12px;padding:0 12px;background:var(--surface)}
.plan-picker>summary span:last-child{color:var(--ink2);font-size:13px}
.plan-picker:not([open]) .plan-list,.plan-picker:not([open]) .plan-archive{display:none}
.plan-picker[open] .plan-list{margin-top:6px}
.plan-head h3{font-size:22px}
.plan-meta{grid-template-columns:1fr}
.exercise-fields{grid-template-columns:repeat(4,minmax(0,1fr))}
.exercise-head{grid-template-columns:auto minmax(0,1fr) auto}
.exercise-menu{grid-column:3;grid-row:1}
.plan-actions{position:sticky;bottom:0;background:var(--surface);padding:10px 0 calc(10px + env(safe-area-inset-bottom));margin:18px -14px -14px;padding-left:14px;padding-right:14px;z-index:2;min-height:var(--plan-bar)}
.plan-actions-spacer{height:calc(var(--plan-bar) + env(safe-area-inset-bottom) + 8px)}
.plan-form .exercise-row,.plan-form .set-row,.plan-form input,.plan-form textarea,.plan-form button{scroll-margin-bottom:calc(var(--plan-bar) + 16px)}
}
.plan-none{padding:10px 4px;color:var(--ink2);font-size:14px}
.static-row{display:flex;justify-content:space-between;gap:10px;border-bottom:1px solid var(--line);padding:10px 0;flex-wrap:wrap}
.static-row .mono{color:var(--ink2)}
.plan-add-set{margin-top:6px;border:1px dashed var(--line);background:none;border-radius:10px;min-height:44px;font:inherit;color:var(--kraft);cursor:pointer}
.plan-undo{border:0;background:none;color:var(--kraft);text-decoration:underline;cursor:pointer;font:inherit;padding:0}
.plan-discard-confirm{max-width:420px;border:1px solid var(--line);border-radius:14px;padding:20px;background:var(--surface);color:var(--ink)}
.plan-discard-confirm::backdrop{background:#211b14a6}
.plan-discard-confirm p{color:var(--ink2);font-size:15px}
.plan-discard-confirm div{display:flex;gap:8px;flex-wrap:wrap;margin-top:14px}
@media(max-height:520px){.plan-actions{position:static}}
`;
