# ADR-044 Strava-Export

Status: vorgeschlagen, 2026-12-21

## Kontext

Makarra hat eine lokale Strava-Vorschau (#481) und einen vorbereiteten Aktivitäts-Formdatensatz (#485). Eine abgeschlossene Einheit soll nun einmalig als Aktivität bei Strava landen. Die Strava-API erlaubt Schreibzugriff mit `activity:write`, verlangt einen Code-Tausch serverseitig und rotiert Refresh-Tokens. Ein Verbindungsabbruch nach dem POST kann den Ausgang offen lassen; ein zweiter POST erzeugt dann eine Dublette. Strava-Daten dürfen nach der API-Policy nicht an Trainer, KI-Coach, MCP oder Modellkontext gehen.

## Entscheidung

- **Feature-Flag aus der Umgebung**: `STRAVA_CLIENT_ID`, `STRAVA_CLIENT_SECRET` und `STRAVA_TOKEN_KEY` schalten die Integration ein. Fehlt eines, antworten alle Strava-Routen `404` außer dem Verbindungsstatus (`enabled: false`), und das Dashboard zeigt kein Panel. Die Werte stehen nicht in `wrangler.jsonc`.
- **OAuth nur im Worker** (`migrations/0050_strava.sql`): `GET /strava/connect` erzeugt einen einmaligen `state`, speichert nur dessen SHA-256 mit Nutzer-ID, Client (`web`, `ios`, `android`) und Ablauf, und bindet ihn zusätzlich an ein `ft_strava`-Cookie. Der Callback prüft Cookie und Zeile, verbraucht den `state` atomar und tauscht den Code in `POST https://www.strava.com/oauth/token`. Gefordert und gespeichert wird ausschließlich `activity:write`; ein breiterer oder fehlender Scope wird abgewiesen.
- **Tokens nur verschlüsselt**: AES-GCM mit einem per HKDF abgeleiteten Schlüssel aus dem eigenen `STRAVA_TOKEN_KEY`. Ohne diesen Schlüssel ist die Integration aus; das Client-Secret verschlüsselt nie. Gespeichert wird `v1.<iv>.<ciphertext>`; Klartext, Code und Tokens erscheinen in keiner Antwort, keinem Log und keiner App.
- **Refresh serialisiert**: Vor dem POST wird ein bald ablaufendes Token erneuert. Der Schreibvorgang ist ein Compare-and-Set auf das gespeicherte Refresh-Token; der Verlierer liest das neue Paar und versucht es erneut. Ein fehlgeschlagener Refresh nach einem gewonnenen Rennen erkennt das rotierte Token und wiederholt mit dem gespeicherten Paar.
- **Ein Export je Einheit**: `strava_exports` ist eindeutig über (`user_id`, `session_id`). Die Zeile wird als `pending` vor dem POST reserviert. Danach ist genau ein Endzustand erlaubt: `sent` (mit Aktivitäts-ID), `failed` (Strava hat abgelehnt) oder `unknown` (Timeout, 5xx, unlesbare Antwort). Ein zweiter Aufruf sendet nie erneut: `sent` wiederholt die Antwort mit `X-Idempotent-Replay`, jeder andere Zustand ist `409`.
- **Trennen und Löschen**: ` DELETE /api/strava/connection` und `POST /strava/disconnect` widerrufen das Token per Basic Auth, setzen wartende Exporte auf `unknown`, löschen Tokens und Aktivitäts-ID. Die Exportzeile bleibt als Dublettenschutz ohne Strava-Link. Kontolöschung widerruft zuerst und löscht Verbindung und Exporte über den Fremdschlüssel-Cascade.
- **Sichtbarkeit**: `account_default` lässt das Feld weg, mit dem Hinweis, dass die Aktivität je nach Strava-Konto öffentlich sein kann. `followers_only` und `only_me` werden wörtlich gesendet. Ein Fehler wiederholt nie mit gelockerter Sichtbarkeit.
- **Keine Strava-Daten im KI-Coach oder MCP**: Die Module `src/mcp`, `src/services/ai-*`, `src/db/ai-*` und `src/routes/ai-*` referenzieren Strava nirgends; ein Test prüft das über alle Serverquellen. Der Kontoexport enthält keine Strava-Zeilen. Das `/api/strava/*`-Interface gibt nur Verbindungsstatus, Vorschau und Exportstatus zurück, nie Athleten-ID oder Token.

## Abgelehnt

- **Code-Tausch in der App**: Der Client-Secret dürfte nicht auf ein Gerät.
- **Tokens im Klartext**: eine D1-Kopie oder ein Backup würde den Zugriff verraten.
- **Mehrere Exporte je Einheit**: nach einem unklaren Ausgang wäre die Dublette nicht mehr zu unterscheiden.
- **Automatischer Neuversand nach Wiederverbindung**: er würde einen unklaren POST wiederholen.
- **`external_id` als Eindeutigkeit**: Strava garantiert sie nicht; die lokale Reservierung ist die einzige Sperre.
- **Strava-Lesen oder Aktivitätshistorie**: `activity:read` und `activity:read_all` bleiben aus.

## Folgen

- Der Nutzer verbindet einmal im Browser (auch aus der App über den System-Browser) und kann jederzeit trennen. Eine bereits gesendete Aktivität bleibt bei Strava.
- Ein `unknown`-Export bleibt dauerhaft gesperrt; der Nutzer prüft in Strava. Ein Lösen dieser Sperre ist eine spätere, ausdrückliche Entscheidung.
- Ein Strava-Abo und eine API-App im Single-Player-Modus sind Voraussetzung; die Werte setzt Henry als Secrets.
