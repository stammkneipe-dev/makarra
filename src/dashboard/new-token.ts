import { escapeHtml } from "../http";
import { accountPage } from "./account";

const SAVE_SCRIPT = `<script>
const secret = document.getElementById("token-secret");
const status = document.getElementById("save-status");
const copy = document.getElementById("copy-token");
const download = document.getElementById("download-token");
if (secret instanceof HTMLTextAreaElement && status && copy && download) {
  copy.hidden = false;
  download.hidden = false;
  copy.addEventListener("click", async () => {
    try {
      await navigator.clipboard.writeText(secret.value);
      status.textContent = "Token kopiert. Bewahre ihn sicher auf.";
    } catch {
      secret.focus();
      secret.select();
      status.textContent = "Kopieren nicht möglich. Der Token ist markiert. Kopiere ihn manuell.";
    }
  });
  download.addEventListener("click", () => {
    const url = URL.createObjectURL(new Blob([secret.value + "\\n"], { type: "text/plain" }));
    const link = document.createElement("a");
    link.href = url;
    link.download = "makarra-api-token.txt";
    link.click();
    URL.revokeObjectURL(url);
    status.textContent = "Download gestartet. Die Datei enthält deinen geheimen Token.";
  });
}
</script>`;

/** Presentation only: the route issues the value once and keeps its no-store header. */
export function newTokenPage(token: string, expiresAt: string | null): string {
  const until =
    expiresAt === null
      ? ""
      : '<p class="note">Gültig bis ' + escapeHtml(expiresAt.slice(0, 10)) + ".</p>";

  return accountPage(
    "Neuer API-Token – Makarra",
    '<div class="page-intro"><p class="eyebrow">Token erstellt</p><h1>Jetzt sicher speichern</h1>' +
      '<p class="lead">Du siehst diesen Token nur einmal. Speichere ihn, bevor du diese Seite verlässt.</p></div>' +
      '<div class="panel"><h2>Dein neuer API-Token</h2><p class="notice">Jeder mit diesem Token kann auf deine Makarra-Daten zugreifen. Teile ihn nur mit einem vertrauenswürdigen Client.</p>' +
      '<label for="token-secret">Geheimer Token</label><textarea class="secret" id="token-secret" rows="4" readonly spellcheck="false" autocomplete="off">' +
      escapeHtml(token) +
      "</textarea>" +
      until +
      '<div class="actions"><button hidden class="primary" type="button" id="copy-token">Token kopieren</button>' +
      '<button hidden type="button" id="download-token">Als Datei speichern</button></div>' +
      '<p id="save-status" class="note" role="status" aria-live="polite">Du kannst den Token auch markieren und manuell kopieren.</p></div>' +
      '<div class="panel"><h2>Danach im Client eintragen</h2><p class="note">Nutze den Token als <code>Authorization: Bearer &lt;API-Token&gt;</code>. Nicht in URLs, Chats oder öffentliche Repositories einfügen. Den Zugriff beendest du mit „Token widerrufen“ in der Übersicht.</p></div>' +
      '<div class="actions"><a class="action" href="/dashboard">Zurück zur Übersicht</a><a class="action" href="/mcp-setup">MCP einrichten</a></div>' +
      SAVE_SCRIPT,
  );
}
