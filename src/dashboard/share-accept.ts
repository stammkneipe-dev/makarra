import { escapeHtml, htmlPage } from "../http";
import type { ShareInvitationPreview, ShareResource } from "../share-types";

/** German pages of the invite link (#81): preview, accepted, and the ways it can fail. */

const RESOURCE_TEXTS: Readonly<Record<ShareResource, string>> = {
  training: "Training",
  plans: "Pläne",
  bodyweight: "Gewicht",
};

const BACK = '<p><a href="/">Zur Startseite</a></p>';

function areas(resources: readonly ShareResource[]): string {
  return resources.map((resource) => RESOURCE_TEXTS[resource]).join(" und ");
}

/** "Henry teilt sein Training mit dir", then one button to accept. */
export function shareInvitationPage(
  preview: Readonly<ShareInvitationPreview>,
  code: string,
  ownLink: boolean,
): string {
  const owner = escapeHtml(preview.owner_name);
  const shared = areas(preview.resources);

  if (ownLink)
    return htmlPage(
      "Eigene Einladung",
      `<h1>Das ist deine eigene Einladung</h1><p>Schick den Link an die Person, mit der du ` +
        `dein ${shared} teilen willst. Er gilt bis ${escapeHtml(preview.expires_at.slice(0, 10))}` +
        ` und nur einmal.</p>${BACK}`,
    );

  return htmlPage(
    "Einladung von " + preview.owner_name,
    `<h1>${owner} teilt ${shared} mit dir</h1>` +
      `<p>Du kannst es dann lesen, aber nichts ändern. ${owner} kann die Freigabe jederzeit ` +
      "zurücknehmen, und du kannst sie jederzeit beenden.</p>" +
      '<form method="post" action="/share/accept">' +
      `<input type="hidden" name="code" value="${escapeHtml(code)}">` +
      '<button type="submit">Annehmen</button></form>' +
      BACK,
  );
}

export function shareAcceptedPage(preview: Readonly<ShareInvitationPreview>): string {
  const owner = escapeHtml(preview.owner_name);

  return htmlPage(
    "Freigabe angenommen",
    `<h1>Angenommen</h1><p>Du siehst jetzt ${areas(preview.resources)} von ${owner} in der ` +
      `Makarra-App unter Einstellungen, Teilen.</p>${BACK}`,
  );
}

export function shareGonePage(): string {
  return htmlPage(
    "Einladung ungültig",
    "<h1>Diese Einladung gilt nicht mehr</h1><p>Sie wurde schon benutzt, ist älter als sieben " +
      `Tage oder wurde nie ausgestellt. Bitte um einen neuen Link.</p>${BACK}`,
  );
}

export function shareUnavailablePage(): string {
  return htmlPage(
    "Gerade nicht möglich",
    "<h1>Gerade nicht möglich</h1><p>Der Anmeldedienst ist nicht erreichbar. Die Einladung " +
      `bleibt gültig, bitte öffne den Link gleich noch einmal.</p>${BACK}`,
  );
}
