import { escapeHtml, htmlPage } from "../http";
import { ACCOUNT_CSS } from "./account-styles";
import { siteFooter, siteHeader } from "./chrome";
import { LOGIN_CSS } from "./login-styles";
import { PRIVACY_URL, SUPPORT_EMAIL } from "./site";
import { SITE_CSS } from "./styles";

/** One login button: the provider's id, its name, and an optional line underneath. */
export interface LoginButton {
  readonly id: string;
  readonly displayName: string;
  readonly hint: string | undefined;
}

const SUPPORT_LINK = `<a href="mailto:${SUPPORT_EMAIL}">${SUPPORT_EMAIL}</a>`;
const PRIVACY_LINK = `<a href="${PRIVACY_URL}">Datenschutz</a>`;
const LOGIN_LOGO = '<img class="login-logo" src="/img/icon-64.png" width="56" height="56" alt="">';

/** Login pages wear the site chrome and the paper stylesheet, like the account pages. */
function loginShell(title: string, content: string): string {
  return htmlPage(
    title,
    siteHeader("anonymous") +
      '<div class="wrap account login-wrap"><section class="login-card panel">' +
      content +
      "</section></div>" +
      siteFooter(),
  ).replace("</head>", `<style>${SITE_CSS}${ACCOUNT_CSS}${LOGIN_CSS}</style></head>`);
}

// Fixed German texts per error reason, without technical terms; the raw query value is never
// reflected. Every text says what to do next.
const LOGIN_ERROR_TEXTS: ReadonlyMap<string, string> = new Map([
  [
    "email_not_verified",
    "Dein Anbieter hat uns keine bestätigte E-Mail-Adresse geschickt. Bitte versuche es mit einem anderen Anbieter.",
  ],
  ["expired", "Die Anmeldung hat zu lange gedauert. Bitte starte sie noch einmal."],
  [
    "invalid_callback",
    "Die Anmeldung ist unvollständig zurückgekommen. Bitte starte sie noch einmal.",
  ],
  ["provider", "Dein Anbieter hat die Anmeldung nicht bestätigt. Bitte versuche es noch einmal."],
  [
    "state",
    "Die Anmeldung wurde in einem anderen Fenster begonnen. Bitte starte sie hier noch einmal.",
  ],
]);

const FALLBACK_ERROR_TEXT = "Da ist etwas schiefgelaufen. Bitte versuche es gleich noch einmal.";

function loginErrorHint(reason: string | undefined): string {
  if (reason === undefined) return "";

  // The only text with a link: escaping happens on the fixed parts, the address is a constant.
  if (reason === "legacy_unmatched")
    return (
      '<p class="error">Wir konnten dein bisheriges Makarra-Konto nicht zuordnen. Es wurde kein ' +
      "neues Konto angelegt. Schreib uns an " +
      SUPPORT_LINK +
      ", dann helfen wir dir weiter.</p>"
    );

  return (
    '<p class="error">' + escapeHtml(LOGIN_ERROR_TEXTS.get(reason) ?? FALLBACK_ERROR_TEXT) + "</p>"
  );
}

function loginButton(button: LoginButton, generic: boolean): string {
  const caption =
    button.hint === undefined
      ? ""
      : '<br><span class="login-caption">' +
        escapeHtml(generic ? "Mit " + button.hint : button.hint) +
        "</span>";

  const label = generic
    ? "Anmelden oder registrieren"
    : "Mit " + escapeHtml(button.displayName) + " anmelden";

  // Provider ids are schema-validated word characters, so they are safe inside the href.
  return (
    '<p><a class="button primary login-button" href="/auth/oidc/' +
    button.id +
    '/start">' +
    label +
    "</a>" +
    caption +
    "</p>"
  );
}

export function loginPage(
  buttons: readonly LoginButton[],
  errorReason: string | undefined,
): string {
  return loginShell(
    "Anmeldung",
    LOGIN_LOGO +
      "<h1>Bei Makarra anmelden</h1>" +
      '<p class="lead">Ein Konto für alle stammkneipe.dev-Apps. Danach bleibt die App angemeldet.</p>' +
      loginErrorHint(errorReason) +
      buttons.map((button) => loginButton(button, buttons.length === 1)).join("") +
      '<p class="login-links">' +
      PRIVACY_LINK +
      "</p>",
  );
}

/**
 * Asked before a first login creates an account while the legacy takeover runs: a user who hid
 * their email at Apple, or used another address, would otherwise end up with an empty second account.
 */
export function signupConfirmPage(email: string): string {
  return loginShell(
    "Neues Konto anlegen?",
    LOGIN_LOGO +
      "<h1>Neues Konto anlegen?</h1>" +
      "<p>Zu <strong>" +
      escapeHtml(email) +
      "</strong> haben wir kein bisheriges Makarra-Konto gefunden.</p>" +
      "<p>Hast du Makarra schon benutzt? Dann melde dich mit einem anderen Anbieter an, am besten " +
      "mit dem, der deine bisherige E-Mail-Adresse kennt.</p>" +
      '<form method="post" action="/auth/signup"><button type="submit">Neues Konto anlegen</button></form>' +
      '<p><a href="/login">Anderen Anbieter wählen</a></p>' +
      "<p><small>Fragen? Schreib uns an " +
      SUPPORT_LINK +
      ".</small></p>",
  );
}
