import { siteFooter, siteHeader } from "./chrome";
import { publicPage } from "./head";

/** A real HTML 404 for unknown paths, so crawlers see no server error. */
export function notFoundPage(): string {
  return publicPage(
    {
      path: null,
      title: "Seite nicht gefunden, Makarra",
      description: "Diese Adresse gibt es nicht.",
      extraHead: "",
    },
    siteHeader("anonymous") +
      '<main class="wrap legal"><h1>Seite nicht gefunden</h1>' +
      "<p>Diese Adresse gibt es nicht. Vielleicht ist sie umgezogen.</p>" +
      '<p><a href="/">Zur Startseite</a></p></main>' +
      siteFooter(),
  );
}
