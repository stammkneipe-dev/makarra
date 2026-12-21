export const ACCOUNT_CSS = `
:root{--accent-ink:#B03A17;--muted:#706859;--danger:#B3261E}
@media(prefers-color-scheme:dark){:root{--accent-ink:#FF6A3D;--muted:#8A847B;--danger:#FF6B60}}
.account{padding-bottom:48px;max-width:1136px;font-variant-numeric:tabular-nums}
.account h1{font-size:clamp(30px,4vw,36px);margin:8px 0 12px;letter-spacing:-.025em}
.account h2{font-size:20px}.account h3{font-size:17px}
.account a,header a,footer a{color:var(--accent-ink)}
header.wrap:has(.places){max-width:1136px;flex-wrap:nowrap;border-bottom:1px solid var(--line);gap:8px}
.places{gap:24px;font-weight:600}
.places a,.places button{display:flex;align-items:center;min-height:60px;text-decoration:none;color:var(--ink2);background:none;border:0;padding:0;font:inherit;cursor:pointer;white-space:pre}
.places a:hover,.places button:hover{color:var(--ink)}
.places a[aria-current],.places button{color:var(--accent-ink);box-shadow:inset 0 -3px var(--accent-ink)}
#trainer-links{position:fixed;inset:64px max(16px,50vw - 460px) auto auto;margin:0;padding:6px;border:1px solid var(--line);border-radius:12px;background:var(--surface);box-shadow:0 12px 32px #120f0a26}
#trainer-links a{min-height:44px;padding:0 18px;border-radius:8px}
#trainer-links a[aria-current]{background:var(--soft);box-shadow:none}
@media(max-width:680px){
header.wrap:has(.places){padding:0 12px}
header:has(.places) .brand{font-size:0;gap:0}
.places{font-size:14px;gap:14px}
.places button span{display:none}
}
.eyebrow{font-size:12px;font-weight:700;letter-spacing:.1em;text-transform:uppercase;color:var(--muted)}
.page-intro{padding:24px 0}.page-intro .lead{font-size:17px;max-width:38em}
.account-layout{display:grid;gap:24px;align-items:start}
.panel{background:var(--surface);border:1px solid var(--line);border-radius:16px;padding:20px;margin-bottom:12px;min-width:0}
.panel p:last-child{margin-bottom:0}.section-heading{display:flex;justify-content:space-between;gap:12px;align-items:center;margin-bottom:16px}
.section-heading h2{margin:0}.badge{font-size:12px;font-weight:600;padding:4px 8px;border-radius:8px;background:var(--paper);color:var(--ink2);white-space:nowrap}
.badge-active{background:var(--soft);color:var(--accent-ink)}
.metrics{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px;margin:0 0 24px}
.metric{padding:16px;border:1px solid var(--line);border-radius:16px;background:var(--surface)}
.metric dt{font-size:13px;color:var(--ink2)}.metric dd{margin:4px 0 0;font-size:28px;font-weight:600;font-family:ui-rounded,-apple-system,sans-serif;font-variant-numeric:tabular-nums}
.account label{display:block;font-size:15px;font-weight:600;margin-bottom:8px}
.account input,.account textarea{width:100%;min-width:0;font:inherit;font-size:16px;color:var(--ink);background:var(--paper);border:1px solid var(--line);border-radius:12px;padding:12px}
.account input{margin:8px 0}.account button,.account .action{display:inline-flex;align-items:center;justify-content:center;min-height:44px;padding:10px 16px;border:1px solid var(--line);border-radius:12px;background:var(--surface);color:var(--ink);font:600 15px/1.4 -apple-system,BlinkMacSystemFont,sans-serif;text-decoration:none;cursor:pointer}
.account .primary{background:var(--fill);color:white;border-color:var(--fill)}
.account .danger{color:var(--danger)}.account button:hover,.account .action:hover{filter:brightness(.95)}
.account [hidden]{display:none}
.account :is(button,input,textarea,a,select,summary):focus-visible{outline:3px solid var(--accent-ink);outline-offset:3px}
.account summary{cursor:pointer;min-height:24px}.account .panel{overflow-wrap:anywhere}
.account .token-list{list-style:none;margin:0;padding:0}.token-row{padding:16px 0;border-top:1px solid var(--line);display:grid;gap:12px}
.token-row:first-child{padding-top:0;border:0}.token-name{display:flex;align-items:center;gap:8px;flex-wrap:wrap}.token-name strong{overflow-wrap:anywhere}
.token-meta{font-size:13px;color:var(--muted);margin:6px 0}.token-note{font-size:15px;color:var(--ink2)}
.token-note strong{color:var(--danger)}.empty{padding:24px 0;color:var(--ink2)}
.notice{background:var(--soft);border-radius:12px;padding:16px;margin-bottom:16px;font-size:15px}
.account code,.account pre{font:13px/1.6 ui-monospace,SFMono-Regular,Consolas,monospace;overflow-wrap:anywhere}
.endpoint{padding:12px;border-radius:12px;background:var(--paper);border:1px solid var(--line)}
.actions{display:flex;gap:8px;flex-wrap:wrap;margin:16px 0}.secret{resize:vertical;font:14px/1.6 ui-monospace,SFMono-Regular,monospace!important;overflow-wrap:anywhere}
.guide{max-width:840px}.guide section.panel{padding:20px;border:1px solid var(--line)}.guide ol,.guide ul{padding-left:24px}.guide li{margin:12px 0}.guide pre{white-space:pre-wrap;background:var(--paper);padding:16px;border-radius:12px;border:1px solid var(--line)}
.guide nav{display:flex;flex-wrap:wrap;gap:12px;margin:0 0 24px}.guide .panel{margin-bottom:24px}.guide h2{scroll-margin-top:24px}
@media(min-width:760px){.account-layout{grid-template-columns:minmax(0,1.65fr) minmax(0,1fr)}.token-row{grid-template-columns:minmax(0,1fr) auto;align-items:center}}
`
  .replaceAll("\n", "")
  .trim();
