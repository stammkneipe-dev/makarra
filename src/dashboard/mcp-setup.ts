import { escapeHtml } from "../http";
import { ACCOUNT_CSS } from "./account-styles";
import { siteFooter, siteHeader } from "./chrome";
import type { Visitor } from "./chrome";
import { publicPage } from "./head";
import { SITE_ORIGIN } from "./site";

const MCP_URL = SITE_ORIGIN + "/mcp";

const COPILOT_CONFIG = JSON.stringify(
  {
    mcpServers: {
      makarra: {
        type: "http",
        url: MCP_URL,
        headers: { Authorization: "Bearer ${MAKARRA_API_TOKEN}" },
        tools: ["*"],
      },
    },
  },
  null,
  2,
);

/** Claude Code installs the plugin from this repo; claude.ai and ChatGPT add the endpoint as a connector. */
function pluginsSection(): string {
  return (
    '<section class="panel" aria-labelledby="plugins"><h2 id="plugins">Claude, ChatGPT, Cursor, Grok, OpenCode und Codex</h2>' +
    "<p>Überall gilt: Der Endpunkt oben, Anmeldung über OAuth im Browser, kein Token nötig.</p>" +
    "<h3>Claude Code</h3><p>Im Terminal oder im Claude-Code-Tab der Desktop-App installierst du das Plugin mit zwei Befehlen:</p>" +
    "<pre><code>/plugin marketplace add stammkneipe-dev/makarra\n/plugin install makarra@stammkneipe-dev</code></pre>" +
    "<h3>Claude im Browser und in der App</h3><p>Im Chat auf claude.ai gibt es keine Plugin-Befehle. Öffne <strong>Einstellungen → Konnektoren → Benutzerdefinierten Konnektor hinzufügen</strong>, trage den Endpunkt ein und wähle <strong>Verbinden</strong>.</p>" +
    "<h3>ChatGPT</h3><p>Auf chatgpt.com im Browser: <strong>Plugins → + → Add custom MCP server</strong>, Name <code>Makarra</code>, Endpunkt eintragen, Anmeldung <strong>OAuth</strong>, Warnung bestätigen und <strong>Create as a plugin</strong>. Im Chat holst du Makarra mit <code>@Makarra</code> dazu. Einrichten geht nur im Browser, und nicht jeder ChatGPT-Plan bietet eigene MCP-Server an.</p>" +
    "<h3>Cursor</h3><p>Öffne <strong>Customize</strong>, importiere das Repository <code>https://github.com/stammkneipe-dev/makarra</code> als Plugin und installiere <strong>Makarra</strong>. Im Agent-Chat geht auch <code>/add-plugin https://github.com/stammkneipe-dev/makarra</code>.</p>" +
    "<h3>Grok</h3><p>Auf grok.com: <strong>Konnektoren → Add a custom connector</strong>, Name und Endpunkt eintragen, <strong>Add MCP</strong> und anmelden. Im Terminal mit Grok Build:</p>" +
    "<pre><code>grok mcp add --transport http makarra " +
    MCP_URL +
    "</code></pre>" +
    "<h3>OpenCode</h3><p>Im Terminal:</p>" +
    "<pre><code>opencode mcp add makarra --global --url " +
    MCP_URL +
    "</code></pre>" +
    "<p>Danach in OpenCode <code>/mcps</code> öffnen, Makarra wählen und anmelden.</p>" +
    "<h3>Codex</h3><p>Im Terminal, danach einmal anmelden:</p>" +
    "<pre><code>codex mcp add makarra --url " +
    MCP_URL +
    "\ncodex mcp login makarra</code></pre>" +
    "<p>Codex CLI, IDE-Erweiterung und ChatGPT-Desktop-App teilen sich diese Einstellung. In der Desktop-App geht es auch über <strong>Einstellungen → MCP servers → Add server</strong> mit <strong>Streamable HTTP</strong>.</p>" +
    '<p class="note">In Firmen-Konten (ChatGPT Business, Grok Business, Claude Team) muss oft ein Admin eigene Konnektoren erst erlauben.</p></section>'
  );
}

/** Public setup instructions contain placeholders only, never user or token data. */
export function mcpSetupPage(visitor: Visitor): string {
  return publicPage(
    {
      path: "/mcp-setup",
      title: "MCP einrichten – Makarra",
      description:
        "Verbinde deinen KI-Agenten mit Makarra: MCP-Endpunkt, Anmeldung, API-Tokens und Hilfe zur Einrichtung.",
      extraHead: `<style>${ACCOUNT_CSS}</style>`,
    },
    siteHeader(visitor) +
      '<main class="wrap account guide"><div class="page-intro"><p class="eyebrow">Makarra für deinen Agenten</p>' +
      '<h1>Deinen Coach mit MCP verbinden</h1><p class="lead">Dein KI-Agent kann dein Trainingslog lesen, Fortschritte auswerten und Trainingspläne in Makarra schreiben.</p>' +
      '<a class="action primary" href="/dashboard#api-tokens">Zur Token-Verwaltung</a></div>' +
      '<nav aria-label="Auf dieser Seite"><a href="#verbindung">Verbindung</a><a href="#zugriff">Zugriff</a><a href="#plugins">Apps und Plugins</a><a href="#client">Client einrichten</a><a href="#hilfe">Fehler beheben</a></nav>' +
      '<section class="panel" aria-labelledby="verbindung"><h2 id="verbindung">Ein Endpunkt, Streamable HTTP</h2>' +
      `<p class="endpoint"><code>${MCP_URL}</code></p>` +
      "<p>Wähle einen Client mit Unterstützung für entfernte MCP-Server über <strong>Streamable HTTP</strong>. Makarra ist kein lokaler stdio-Server und bietet hier keinen separaten alten SSE-Endpunkt.</p>" +
      "<p>Verfügbar sind Werkzeuge für Training, Körpergewicht, Statistiken, Übungen, Pläne, Vorlagen und Programme. Dein Agent kann Training und Gewicht eintragen. Geloggte Trainings, Sätze und Wiegewerte kann er über MCP nicht löschen.</p>" +
      '<p class="note">Prüfe jede Schreibaktion, bevor du sie freigibst. Welche Werkzeuge dein Agent nutzt, hängt auch von deinem Client ab.</p></section>' +
      '<section class="panel" aria-labelledby="zugriff"><h2 id="zugriff">Wähle den Zugriff für deinen Client</h2>' +
      "<h3>OAuth, wenn dein Client es unterstützt</h3><p>Ein kompatibler MCP-Client startet die Anmeldung im Browser. Melde dich bei Makarra über Ory an und bestätige den Zugriff der App. Makarra verwaltet die MCP-OAuth-Verbindung separat. Dein Ory-Login-Token gehört nicht in die Client-Konfiguration.</p>" +
      '<p class="note">Der Client muss Makarra als entfernten MCP-Server mit OAuth unterstützen. Eine beliebige OAuth-Anmeldung oder ein Browser-Cookie ersetzt diese Verbindung nicht.</p>' +
      "<h3>API-Token für Clients mit eigenen HTTP-Headern</h3><ol>" +
      '<li>Öffne die <a href="/dashboard#api-tokens">Token-Verwaltung</a> und melde dich über Ory an.</li>' +
      "<li>Gib deinem Client einen erkennbaren Token-Namen und wähle <strong>Token erstellen</strong>.</li>" +
      "<li>Kopiere den Token oder speichere ihn als Datei. Der geheime Wert erscheint nur einmal.</li>" +
      "<li>Hinterlege im Client den Header <code>Authorization: Bearer &lt;API-Token&gt;</code>.</li></ol>" +
      "<p>Neue Tokens beginnen mit <code>stk_v1_</code>. Makarra erstellt sie über Talos für den Bereich <code>makarra</code>. Maßgeblich ist das beim Erstellen angezeigte Ablaufdatum. Ältere <code>ft_</code>-Tokens bleiben gültig, solange sie nicht widerrufen sind. Du musst bestehende Clients nicht allein wegen des Präfixes umstellen.</p>" +
      '<p class="notice">Bewahre Tokens im geschützten Speicher deines Clients oder einem Passwortmanager auf. Eine heruntergeladene Datei enthält das Geheimnis im Klartext. Keine Tokens in URLs, Chats, Screenshots oder öffentliche Repositories einfügen.</p>' +
      "<p>Mit <strong>Token widerrufen</strong> beendest du den Token-Zugriff in Makarra sofort. OAuth-Apps trennst du unabhängig davon unter <strong>Verbundene Apps</strong>.</p></section>" +
      pluginsSection() +
      '<section class="panel" aria-labelledby="client"><h2 id="client">Client einrichten und prüfen</h2>' +
      "<p>Füge einen entfernten HTTP-MCP-Server namens <code>makarra</code> hinzu. Trage den Endpunkt oben ein. Wähle die vom Client unterstützte Anmeldung oder den Bearer-Header.</p>" +
      "<h3>Beispiel: Copilot in VS Code</h3><p>Für den Copilot-Harness gehört diese Konfiguration in deine persönliche <code>~/.copilot/mcp-config.json</code>. Setze <code>MAKARRA_API_TOKEN</code> in der Umgebung des Hosts, auf dem Copilot läuft. Das Beispiel enthält nur eine Variablenreferenz.</p>" +
      "<pre><code>" +
      escapeHtml(COPILOT_CONFIG) +
      "</code></pre>" +
      '<p class="note">Nicht unverändert in andere Clients kopieren. Der Copilot-Harness nutzt <code>mcpServers</code> und <code>${NAME}</code>. Die ältere VS-Code-Konfiguration nutzt <code>servers</code> und andere Variablen. Eingabe-Prompts werden nicht automatisch übernommen. <a href="https://code.visualstudio.com/docs/agents/reference/mcp-configuration">Offizielle VS-Code-Konfiguration</a>.</p>' +
      "<h3>Mit einem Lesezugriff beginnen</h3><p>Bitte deinen Agenten: „Lies mit den Makarra-Werkzeugen meine Trainingsstatistik dieser Woche. Ändere keine Daten.“ Prüfe, ob ein Makarra-Werkzeug tatsächlich aufgerufen wurde. Eine plausible Antwort allein bestätigt keine Verbindung.</p>" +
      '<p class="note">Clients mit ausschließlich stdio, ohne entfernte HTTP-Server oder ohne passende Authentifizierung können diesen Endpunkt nicht direkt nutzen.</p></section>' +
      '<section class="panel" aria-labelledby="hilfe"><h2 id="hilfe">Wenn die Verbindung nicht klappt</h2>' +
      "<ul><li><strong>401:</strong> Prüfe den Bearer-Header, den vollständigen Token und sein Ablaufdatum. Ein widerrufener Token funktioniert nicht mehr. Bei OAuth melde die App erneut an.</li>" +
      "<li><strong>403:</strong> Prüfe Client- und Organisationsrichtlinien. Makarra lehnt Browser-Anfragen mit fremdem Origin ab. Nutze die unterstützte MCP-Verbindung deines Clients, statt Schutzregeln zu umgehen.</li>" +
      "<li><strong>503:</strong> Der Identitätsdienst kann vorübergehend nicht erreichbar sein. Warte eine Minute und versuche es erneut.</li>" +
      "<li><strong>Netzwerkfehler:</strong> Prüfe HTTPS-Endpunkt, Verbindung, Proxy und Firewall. Ein Aufruf in der Browser-Adresszeile ist kein MCP-Funktionstest.</li>" +
      "<li><strong>Keine Werkzeuge:</strong> Prüfe Streamable-HTTP-Unterstützung, aktivierten Server und Werkzeugfreigaben. Lade die Werkzeugliste im Client neu.</li></ul>" +
      '<p>Nutze den <a href="/support">Makarra-Support</a>, wenn der Fehler bleibt. Teile Statuscode und Client-Version, aber niemals deinen Token.</p></section></main>' +
      siteFooter(),
  );
}
