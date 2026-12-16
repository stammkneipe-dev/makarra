// Colors are the app's paper tokens from docs/ios/design-tokens.md, light and dark.
export const SITE_CSS = `
:root{color-scheme:light dark;--paper:#F4EFE6;--surface:#FBF8F2;--ink:#1F1B16;--ink2:#5E574D;
--line:#DDD5C8;--kraft:#B03A16;--fill:#C4411A;--soft:#F7DDD2}
@media (prefers-color-scheme:dark){:root{--paper:#121212;--surface:#1C1C1C;--ink:#EDEAE4;
--ink2:#A8A39B;--line:#2E2E2E;--kraft:#FF6A3D;--soft:#3A1E14}}
*{box-sizing:border-box}
body{margin:0;background:var(--paper);color:var(--ink);line-height:1.5;
font:17px/1.5 -apple-system,BlinkMacSystemFont,"SF Pro Text","Segoe UI",Roboto,Helvetica,Arial,sans-serif}
a{color:var(--kraft)}
.wrap{max-width:1040px;margin:0 auto;padding:0 20px}
header{display:flex;align-items:center;justify-content:space-between;padding:16px 0}
header{gap:16px;flex-wrap:wrap}header nav{display:flex;gap:16px;align-items:center;font-size:15px}
.brand{display:flex;align-items:center;gap:10px;font-weight:700;font-size:20px;color:var(--ink);
text-decoration:none}
.brand img{border-radius:8px}
h1{font-size:clamp(32px,7vw,52px);line-height:1.1;margin:24px 0 16px;letter-spacing:-.02em}
h2{font-size:24px;line-height:1.25;margin:0 0 8px}
h3{font-size:19px;margin:0 0 6px}
p{margin:0 0 12px}
.lead{font-size:19px;color:var(--ink2);max-width:34em}
.button{display:inline-block;background:var(--fill);color:#fff;font-weight:600;font-size:18px;
padding:14px 22px;border-radius:12px;text-decoration:none;margin:8px 0 12px}
.button:focus-visible,a:focus-visible{outline:3px solid var(--kraft);outline-offset:3px}
.note{font-size:15px;color:var(--ink2)}
.store-badge{display:inline-block;margin:8px 0 12px}
.store-badge img{display:block;height:40px;width:auto}
.android-links{display:flex;flex-wrap:wrap;gap:12px;margin-top:12px}
.android-links a{font-weight:600}
.hero{display:grid;gap:24px;align-items:center;padding-bottom:40px}
.shot{display:block;width:100%;max-width:280px;height:auto;border-radius:28px;
border:1px solid var(--line);margin:0 auto}
section{padding:32px 0;border-top:1px solid var(--line)}
.grid{display:grid;gap:12px;margin-top:16px}
.card{background:var(--surface);border:1px solid var(--line);border-radius:16px;padding:16px}
.card p{margin:0;color:var(--ink2)}
.shots{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin-top:24px}
.shots .shot{max-width:280px}
.free{background:var(--soft);border-radius:16px;padding:20px;border:0}
footer{padding:24px 0 40px;font-size:15px;color:var(--ink2);border-top:1px solid var(--line)}
footer nav{display:flex;flex-wrap:wrap;gap:16px;margin-bottom:8px}
.legal{max-width:40em;padding-bottom:40px}
@media (min-width:760px){.hero{grid-template-columns:1.2fr 1fr}.grid{grid-template-columns:1fr 1fr 1fr}
.shots{max-width:600px}}
`
  .replaceAll("\n", "")
  .trim();
