import { escapeHtml } from "../http";

/**
 * The trainer studio's endurance sheet: a blank recipe editor for run, bike and swim with blocks,
 * repeats, steps, targets and live totals. The totals come from the Worker's T1 summarizer through
 * the preview route, so the browser never owns a second copy of the calculation.
 */
export function enduranceSheet(today: string): string {
  return `<form class="endurance-form plan-sheet" hidden novalidate>
  <div class="plan-head"><div><p class="plan-kicker mono">Ausdauer</p><h3>Neue Ausdauereinheit</h3></div><button type="button" class="danger endurance-delete" hidden>Einheit löschen</button></div>
  <div class="plan-meta"><label>Titel<input name="title" placeholder="z. B. 6×400 m" required maxlength="120"></label>
  <label>Trainingstag<input name="planned_on" type="date" min="${escapeHtml(today)}" value="${escapeHtml(today)}" required></label></div>
  <div class="plan-meta"><label>Disziplin<select name="discipline"><option value="run">Laufen</option><option value="bike">Rad</option><option value="swim">Schwimmen</option></select></label>
  <label class="endurance-pool" hidden>Beckenlänge (m)<input name="pool_length_m" type="number" min="10" max="100" value="25"></label></div>
  <label>Notiz (optional)<textarea name="notes" rows="1" maxlength="2000"></textarea></label>
  <p class="endurance-reason"></p>
  <div class="endurance-bar"><p class="mono"><span class="endurance-total">0:00</span> geplant</p><button type="button" class="action endurance-add-block">+ Block</button></div>
  <ol class="endurance-blocks"></ol>
  <output class="endurance-summary" role="status"></output>
  <div class="plan-actions"><output class="endurance-status" role="status"></output><button type="button" class="action endurance-reset">Zurücksetzen</button><button type="submit" class="primary endurance-save">Speichern</button></div>
</form>`;
}

export const ENDURANCE_CSS = `
.endurance-form .plan-meta{display:grid;grid-template-columns:minmax(0,1fr) 190px;gap:14px;margin:18px 0 4px}
.endurance-form .plan-meta>label{display:block;min-width:0}
.endurance-form>label{display:block;margin-top:14px}
.endurance-form .endurance-pool[hidden]{display:none}
.endurance-form :is(input,textarea,select){display:block;width:100%;margin:4px 0 0;padding:10px 12px;min-height:44px;border:1px solid var(--line);border-radius:8px;background:var(--paper);font:inherit;color:var(--ink)}
.endurance-form textarea{resize:vertical}
@media(max-width:540px){.endurance-form .plan-meta{grid-template-columns:1fr;gap:0}}
.endurance-picker{margin-top:14px;border-top:1px solid var(--line);padding-top:8px}
.endurance-picker summary{display:flex;justify-content:space-between;gap:8px;cursor:pointer;padding:6px 0;color:var(--ink2)}
.endurance-picker:not([open]) .endurance-list{display:none}
.endurance-picker:has(.endurance-list:empty){display:none}
.endurance-list{list-style:none;margin:6px 0 0;padding:0}
.endurance-list .plan-row{width:100%}
.endurance-form .plan-head{align-items:center}
.endurance-bar{display:flex;justify-content:space-between;align-items:center;gap:12px;margin:18px 0 8px;padding-top:14px;border-top:1px solid var(--line)}
.endurance-bar p{margin:0;color:var(--ink2)}
.endurance-total{font-weight:750;color:var(--ink);font-variant-numeric:tabular-nums}
.endurance-blocks{list-style:none;padding:0;margin:0;display:grid;gap:12px}
.endurance-block{border:1px solid var(--line);border-radius:14px;padding:12px;background:var(--paper)}
.endurance-block-head,.endurance-step-head{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.endurance-block-head strong{font-size:14px;color:var(--mark);text-transform:uppercase;letter-spacing:.04em}
.endurance-block-head label{display:flex;align-items:center;gap:6px;margin:0;font-size:14px}
.endurance-block-head input{width:64px;min-height:38px;padding:4px 8px}
.endurance-block-head .endurance-grow{flex:1}
.endurance-steps{list-style:none;padding:0;margin:10px 0;display:grid;gap:10px}
.endurance-step{border-top:1px dashed var(--line);padding-top:10px}
.endurance-step:first-child{border-top:0;padding-top:0}
.endurance-step-fields{display:flex;gap:8px;flex-wrap:wrap;margin-top:8px}
.endurance-step-fields label{display:flex;flex-direction:column;gap:2px;font-size:13px;color:var(--ink2);min-width:96px}
.endurance-step-fields :is(input,select){width:auto;min-height:40px;padding:6px 8px}
.endurance-step select,.endurance-block select{width:auto;min-width:120px;min-height:40px;padding:6px 8px}
.endurance-measure{display:flex;gap:6px;align-items:center;font-size:14px}
.endurance-measure label{display:flex;align-items:center;gap:4px;margin:0}
.endurance-form .endurance-icon{border:0;background:transparent;color:var(--ink2);font-size:18px;line-height:1;min-width:36px;min-height:36px;padding:0 8px;border-radius:8px;cursor:pointer}
.endurance-form .endurance-icon:hover{background:var(--soft);color:var(--ink)}
.endurance-form .endurance-icon:disabled{opacity:.35;cursor:default}
.endurance-summary{display:block;margin:12px 0;padding:10px 12px;border-radius:12px;background:var(--soft);font-variant-numeric:tabular-nums;font-size:15px}
.endurance-summary:empty{display:none}
.endurance-summary.bad{background:var(--warn, #fdecea);color:var(--bad, #8a1c1c)}
.endurance-status{margin-right:auto;color:var(--ink2);font-size:14px}
.endurance-delete{margin-left:auto}
@media(max-width:540px){.endurance-block-head input{width:56px}.endurance-step-fields label{min-width:80px}}
`;

/** The sheet's browser code: blocks, steps, live totals from the preview route, save and delete. */
