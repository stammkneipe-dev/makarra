# ADR-027 Client-Version am Worker-Grenzübergang

## Kontext

Die Auth-Migration (#176) entfernt den alten Access-Handoff. Danach kann ein installierter alter App-Build nicht mehr anmelden, ohne dass der Nutzer erfährt, warum. Bis heute kennt der Worker die Version des Aufrufers nicht; eine Anfrage ist nur ein Bearer-Token.

Die Apps sind vier Prozesse: iOS, watchOS, Android, Wear OS. watchOS und Wear OS sprechen heute nicht selbst mit der API, sondern schicken Befehle über das Telefon (`WatchChannel`, Wearable Data Layer, ADR-014 und ADR-021); die HTTP-Anfrage stellt der Telefon-Client. Der Header trägt deshalb die Plattform des Prozesses, der die Anfrage tatsächlich sendet. Die Worker-Seite akzeptiert trotzdem alle vier Plattformwerte, damit ein Watch-Client, der später direkt ruft, nichts Neues braucht.

AGENTS.md Regel 6 verlangt, dass installierte App-Versionen weiter gegen den neuen Worker laufen. Eine Mindestversion ist deshalb standardmäßig leer.

## Entscheidung

**Datenform zuerst.** Der Header ist `X-Makarra-Client: <platform>/<versionName> (<build>)`, `platform ∈ ios|watchos|android|wearos`. `src/domain/client-version.ts` liest ihn an der Grenze in einen diskriminierten Typ:

```ts
type ClientVersion =
  | { kind: "known"; platform: ClientPlatform; version: string; build: string }
  | { kind: "unknown" };
```

Fehlt der Header, ist er kaputt, hat die Version ein Suffix wie `-beta`, oder ist die Plattform unbekannt, ist das Ergebnis `unknown`. `unknown` wird nie abgewiesen und wirft nie. Web, MCP und API-Key-Aufrufer senden keinen Header und bleiben unberührt.

**Mindestversionen als Konfiguration.** `CLIENT_VERSION_GATE` ist ein Wrangler-Var mit JSON, Standard `"{}"`:

```json
{"ios":{"minimum":"1.2","store":"https://…"},"android":{"minimum":"0.2.0"}}
```

`minimum` ist eine Punktzahl aus Ziffern, `store` ist optional. Jeder Plattform-Eintrag wird einzeln gelesen: ein Tippfehler bei Android schaltet den iOS-Gate nicht ab, und ein komplett kaputtes JSON schaltet gar nichts ab. Ein Eintrag ohne gültige `minimum` wird ignoriert.

**Vergleich.** Numerisch, fehlende Teile zählen als 0: `1.2` = `1.2.0`, `1.10` > `1.9`. Gleich oder höher passiert, darunter antwortet der Worker mit `426 Upgrade Required`:

```json
{"error":{"code":"client_outdated","message":"This app version is no longer supported. Please update.","details":{"platform":"ios","minimum":"1.2","store_url":"https://…"}}}
```

`store_url` fehlt, wenn keine `store` konfiguriert ist. Der Code steht im OpenAPI-Vertrag und in den `ErrorCode`-Enums beider Apps.

**Apps.** iOS setzt den Header in `APIClient.makeRequest` aus `CFBundleShortVersionString` und `CFBundleVersion`; Android in `OkHttpMakarraApi.call` aus `BuildConfig.VERSION_NAME` und `BuildConfig.VERSION_CODE` (kein Lesen von `build.gradle`). Beide lesen die App-Version über einen injizierbaren Wert, damit Tests keinen echten Bundle brauchen.

Bei `client_outdated` (oder HTTP 426) zeigt die App einen blockierenden "Bitte aktualisieren"-Bildschirm mit Store-Link. Sie meldet sich **nicht** ab und löscht weder Outbox noch Entwürfe: nach dem Update läuft alles weiter. Android nutzt `store_url` aus der Antwort und fällt ohne Link auf die GitHub-Releases-Seite zurück, weil FOSS-Builds nicht im Play Store liegen.

**Beobachtbarkeit.** Jede Anfrage mit gültigem Header schreibt eine Zeile `client request <platform> <version> <build>` (console.warn, wie die übrigen strukturierten Zeilen im Worker). Keine Nutzer-ID, kein Token. Das ist die Eingabe für das Q10-Kriterium: Anteile je Plattform und Version aus den Worker-Logs zählen.

## Abgelehnt

- Harte Ablehnung ohne Header. Web, MCP und API-Key-Clients senden keinen und dürfen nicht brechen.
- `426` ohne stabilen Code, nur mit Status. Die App muss den Fall von einem generischen HTTP-Fehler unterscheiden können.
- Mindestversion im Code statt in der Konfiguration. Ein Deploy nur zum Anheben einer Zahl wäre nötig, und ein Rollback wäre ein zweiter Deploy.
- Header in den Watch-Apps erzwingen, obwohl sie keinen HTTP-Client haben. Das wäre ein zweiter Netzwerkpfad nur für den Header.
- Abmelden bei `client_outdated`. Der Token bleibt gültig; ein Update soll den Entwurf nicht kosten.

## Folgen

Ohne gesetzte `CLIENT_VERSION_GATE`-Einträge ändert sich nichts; `mise run check` und die installierten Apps bleiben grün. Vor dem Entfernen des Legacy-Handoffs setzt der Betrieb pro Plattform eine `minimum` und optional einen Store-Link.

Builds von vor diesem PR senden keinen Header und werden deshalb nie abgewiesen: der Gate kann sie nicht zum Update auffordern. Für den #176-Schnitt heißt das, der Legacy-Handoff bleibt erreichbar, bis diese Tester von Hand aktualisiert haben, oder er wird abgeschaltet und sie melden sich nach dem Update neu an. Builds, die den Header senden, `client_outdated` aber noch nicht kennen, sehen einen generischen 426-Fehler; der blockierende Bildschirm wirkt ab dem Build, der diesen Code kennt.

Die 426-Antwort steht als Code und Details im Error-Schema, nicht an jeder Operation in `openapi.json`; der Status gilt einheitlich für alle API-Routen. Die Version, ab der ein Build zu alt ist, ist eine Betriebsentscheidung, keine des Codes.
