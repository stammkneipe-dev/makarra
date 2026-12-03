import { htmlPage } from "../http";

/** The signed-in token page. Shows no training data. */
export function dashboardPage(): string {
  return htmlPage(
    "Makarra",
    '<p><a href="/">Startseite</a></p>' +
      "<h1>Makarra</h1>" +
      "<h2>API-Token</h2>" +
      '<form method="post" action="/tokens">' +
      '<label>Name <input name="name" required maxlength="80" value="iPhone"></label> ' +
      '<button type="submit">Token anlegen</button></form>' +
      '<form method="post" action="/logout"><button type="submit">Abmelden</button></form>',
  );
}
