// Login-only layout on top of SITE_CSS/ACCOUNT_CSS (paper tokens, light and dark).
export const LOGIN_CSS = `
.login-wrap{display:grid;place-items:center;padding:40px 20px 56px}
.login-card{max-width:420px;width:100%;text-align:center;padding:32px 28px}
.login-logo{border-radius:14px}
.login-card h1{font-size:28px;margin:16px 0 8px}
.login-card .lead{margin:0 auto 20px;font-size:17px}
.login-button{display:block;text-align:center;margin:0 0 8px}
.login-caption{color:var(--ink2);font-size:15px}
.login-card .error{text-align:left;background:var(--soft);border-radius:12px;padding:12px 16px;margin:0 0 20px}
.login-card button{width:100%;background:var(--fill);color:#fff;border:0;border-radius:12px;
padding:14px 22px;font:600 18px/1.5 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,Helvetica,Arial,sans-serif;cursor:pointer}
.login-card button:focus-visible{outline:3px solid var(--kraft);outline-offset:3px}
.login-links{font-size:15px;color:var(--ink2);margin:20px 0 0}
`
  .replaceAll("\n", "")
  .trim();
