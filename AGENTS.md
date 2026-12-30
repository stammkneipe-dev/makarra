# AGENTS.md

Du arbeitest an Makarra. Ein Cloudflare Worker mit D1 speichert Nutzer, Training und Körpergewicht und läuft auf `makarra.stammkneipe.dev`. Nutzer melden sich per OIDC an (ADR-002), jeder legt API-Tokens für seinen Coach-Bot an, und das Dashboard ist deutsch. Die iOS-App liegt in `ios/`. Die Android-App liegt in `android/`, Vertrag `docs/android/PLAN.md` (ADR-020 bis ADR-023). Übungsbilder liegen im öffentlichen R2-Bucket `makarra-images` hinter `images.makarra.stammkneipe.dev`, ohne Worker.

Lies zuerst diese Datei, dann [PLAN.md](PLAN.md) und [docs/09-tooling.md](docs/09-tooling.md).

## Drei harte Regeln

1. Vor dem Abschluss jeder Aufgabe muss `mise run check` grün sein. Rot ist nicht fertig.
2. Leitplanken nicht lockern. Das gilt für `oxlint.config.ts`, `tools/oxlint/**`, `tsconfig*.json`, `.dependency-cruiser.cjs`, `.oxfmtrc.json`, `mise.toml`, `scripts/guard.mjs`, `scripts/guard/**` und `.github/**`. Kein Abschwächen einer Regel, auch keiner anti-slop-Regel. Kein `@ts-ignore`, kein `@ts-nocheck`, kein `oxlint-disable` ohne `-- Begründung`. Eine Änderung an diesen Dateien braucht einen ADR und Henrys Freigabe (`CODEOWNERS`).
3. Keine neue Abhängigkeit ohne ADR und ohne Zeile in `docs/dependencies.md`.

## Wo was steht

| Thema                                   | Datei                                       |
| --------------------------------------- | ------------------------------------------- |
| Umsetzung, Schema, API, Phasen          | `PLAN.md`                                   |
| Auth-Revision: Multi-User, OIDC, Tokens | `docs/decisions/ADR-002-oidc-multi-user.md` |
| Tooling und Modulgrenzen                | `docs/09-tooling.md`                        |
| Warum die Leitplanken so aussehen       | `docs/decisions/ADR-001-leitplanken.md`     |
| Abhängigkeiten                          | `docs/dependencies.md`                      |
| OpenAPI-Vertrag (generiert)             | `openapi.json`                              |
| JSON-Formen ohne Verhalten              | `src/types.ts`                              |
| D1-Migrationen                          | `migrations/`                               |
| Android-App, Wear, Health Connect       | `docs/android/PLAN.md`                      |

## Layout

```
src/index.ts       Worker-Einstieg. Einziger Default-Export.
src/types.ts       JSON-Formen aus PLAN.md
src/auth.ts        Sessions, API-Tokens, Cookie-Handling
src/oidc.ts        Provider-Konfiguration, Login-Flow
src/domain/        reine Funktionen. Kein Hono, kein D1
src/db/            SQL. Kein Hono, keine Routen
src/services/      von REST und MCP geteilte Abläufe. Kein Hono, keine Routen
src/routes/        HTTP
src/mcp/           MCP-Tools. Keine Routen (ADR-008)
src/dashboard/     HTML. Kein D1-Modul, kein Hono
migrations/        D1
tools/oxlint/anti-slop/   vendored, nicht anfassen
android/           Phone und Wear OS. Eigenes Gradle-Gate, nicht Teil von `mise run check`.
docs/android/      Android-Plan und Abhängigkeiten
```

## Lokal testen

- Vor dem ersten Lauf `df -h` und `uptime` prüfen. Pro Mac schwere Builds mit den anderen Agenten abstimmen. Vor einem Neustart das laufende Log und die Auslastung prüfen. Kein zweiter Check im selben Worktree.
- Worker: einmal `mise run install` im frischen Worktree. Beim Entwickeln `mise exec -- pnpm exec vitest run test/domain-strava-description.spec.ts`. Isolation beibehalten. Zum Abschluss auf dem fertigen Stand `mise run check` mit allen Tests. Ohne Inhaltsänderung nach `git add` ist kein zweiter Durchlauf nötig.
- iOS: [lokale Tests](docs/ios/local-tests.md). Für eine Änderung gezielt `ios/scripts/simulator_tests.py Makarra -only-testing:MakarraTests/ProjectTests` oder `ios/scripts/a11y.sh -only-testing:MakarraUITests/AccessibilityAuditTests`. Ohne Filter startet `a11y.sh` **alle** UI-Tests. `ios/scripts/check.sh` führt das vollständige iOS-Gate aus. Kein separater Vorab-Build. Den eigenen Build-Ordner bis zum Ende behalten.
- Android: `export JAVA_HOME="$(mise where java@temurin-21)"` direkt in der Shell setzen. Unter `android/` zuerst z. B. `./gradlew :app:testFossDebugUnitTest --tests '*Gym*'`. Inkrementell bauen, kein routinemäßiges `clean`. Am Ende `./gradlew check`.
- Bei UI-Arbeit zuerst die freien Testgeräte prüfen. Nur nach Absprache exklusiv verwenden. [iPhone 14 Pro](docs/ios/device-tests.md): exakte freigegebene UDID und `DeviceTest`. [Pixel 6](docs/android/maestro.md): Seriennummer unabhängig abgleichen, `MAKARRA_PIXEL_SERIAL` setzen, nur ein lokaler Maestro-Lauf. Ausschließlich isolierte Test-IDs, Demodaten und bei Bedarf lokale Worker. Nie `dev.stammkneipe.makarra` auf dem Gerät installieren, starten oder löschen. Gerätebeleg oder konkreten Blocker im Bericht festhalten. Die Plattform-Gates bleiben Pflicht.

## Release-Screenshots

Für Screenshot-Aufgaben zuerst `docs/ios/screenshots.md` lesen. Watch-Marketingbilder über `ios/scripts/watch_screenshots.py` mit Demo-Snapshots und echten Views aufnehmen. Capture getrennt von Health-/Sync-Tests halten; keine Login-/Health-Schleifen für reine Bilder. Nur eigene Simulatoren nutzen, PNGs prüfen und aufräumen. Das Tool lädt nichts hoch und reicht nichts ein. Release-Aktionen brauchen Henrys Freigabe.

## TestFlight

Jeder Upload über `ios/scripts/testflight.sh` (weiter nur mit Henrys Freigabe) verteilt den Build danach über `ios/scripts/testflight_distribute.py` an die interne Gruppe UND die öffentliche externe Gruppe und reicht ihn zur Beta-App-Prüfung ein. Der reine Upload erreicht nur `Intern` (Gruppe mit Zugriff auf alle Builds); extern sichtbar wird der Build erst nach der Beta-Freigabe. Nach jedem Upload in App Store Connect beide Gruppen prüfen (intern: `Intern`, extern: `Öffentlich`, der Public-Link-Einstieg aus `src/dashboard/site.ts`). Die Verteilung ist idempotent und lässt sich ohne neuen Upload mit `--version`/`--build-number` wiederholen (`--dry-run` und `--list` ändern nichts).

## Android

Der Vertrag steht in `docs/android/PLAN.md`. `cd android && ./gradlew check` ist das Gate für Phone und Wear. `mise.toml` und `.github/**` bleiben unangetastet, bis Henry das freigibt. Eine neue Android-Bibliothek braucht eine Zeile in `docs/android/dependencies.md` und im Version-Catalog. Sie gehört nicht in `docs/dependencies.md`. Signaturen in `android/core/model` nicht umbenennen.

dependency-cruiser erzwingt die Grenzen. Namen der Regeln: `domain-pure`, `db-not-http`, `dashboard-not-storage`, `mcp-not-routes`, `services-not-http`, `no-circular`, `no-orphans`, `not-to-dev-dep`, `not-to-unresolvable`.

## Parallele Agenten und Worktrees

Wenn mehrere Agenten gleichzeitig am Repo arbeiten (eigener Branch, eigener Worktree von `origin/main`):

- **Vor dem PR `git merge origin/main`** (kein Rebase, kein Force-Push) und Konflikte selbst lösen. So kommen Konflikte nicht erst beim Mergen ans Licht.
- **Nummern prüfen:** Migrationen und ADRs vor dem Commit gegen `ls migrations | tail -3` und `ls docs/decisions | tail -3` abgleichen; doppelte Nummern umbenennen (Migrationen nur, solange sie nirgends angewendet sind). Je Migration eine Nummer, keine Lücke nötig, aber nie doppelt.
- **`ios/Shared/Localizable.xcstrings` nie textuell mergen.** Bei Konflikt die Datei aus `main` nehmen und die neuen Schlüssel per JSON-Schlüssel-Merge oder über `strings-sync` ergänzen. Android-Strings in `values/`, `values-en/`, `values-es/` und `values-pt/` zusammenführen. Jede neue Zeichenkette in allen vier Sprachen `de`, `en`, `es`, `pt`.
- **`strings-sync.sh --check` braucht einen Build** (`.stringsdata`); ohne ihn ist der Exit 1 kein Inhaltsfehler.
- **Eigene Build-Verzeichnisse:** DerivedData, `.xcresult` und Emulator-Snapshots unter `build/` im eigenen Worktree; nach Abschluss löschen. Eigene Simulatoren/Emulatoren benennen, höchstens einen gleichzeitig booten, am Ende herunterfahren und löschen. Nie Prozesse, Simulatoren oder Worktrees anderer Agenten beenden oder löschen.
- **Festplatte im Blick behalten:** `df -h`. Eine volle Platte korrumpiert Gradle-/KSP-Caches und bricht `xcodebuild` ab. Bei unerklärlichen Buildfehlern zuerst Platz prüfen und nur eigene Caches entfernen. Die Plattform-Gates (iOS/Android) laufen nicht im `check`-Job der CI, sondern müssen lokal laufen und im PR mit Ergebnis stehen.
- **Jede Runde eine kurze Statusdatei schreiben**, nie still stoppen. Blocker konkret nennen. Am Ende kleiner Bericht: PR-Link, gelaufene Checks, offene Punkte.
- **Agenten mergen nicht.** Der Koordinator prüft exakten Head, CI und bei Auth, Rechten und Datenzugriff ein Review und merged.

## Architektur, kurz

1. Ein Besitzer pro Fakt. Sätze liegen in D1. Wochen, Bestleistungen, Progression und der Gewichtstrend sind reine Funktionen in `src/domain`.
2. JSON, Formulare und D1-Zeilen werden an der Grenze mit Zod gelesen. Danach nur die Typen aus `src/types.ts`. Kein `unknown` als Parameter, kein `typeof` zum Sortieren von Rohdaten, kein `as` ohne `// SAFETY:`.
3. Auth nach ADR-002 und ADR-015: OIDC-Login mit openid-client und PKCE (Ory auf `auth.stammkneipe.dev`). Sessions und ältere `ft_`-Tokens sind opake Zufallswerte, in D1 liegt nur der SHA-256-Hash; neue API-Tokens (`stk_v1_`) laufen über das Identity-Gate (Talos). Vergleiche laufen über SHA-256 und `crypto.subtle.timingSafeEqual`. Nicht mit `===`.
4. Der Worker-Einstieg darf als einziger Modul-Default-Export bleiben, weil die Runtime das verlangt.
5. Kein `vi.mock`. Tests laufen im Workers-Vitest-Pool gegen D1.
6. Installierte App-Versionen laufen weiter gegen den neuen Worker. Neue Enum-Werte (Übungsart, Trainingstyp) darf eine alte App nicht kennen müssen: Listen in iOS dekodieren über `KnownElements` und überspringen Unbekanntes. Felder nur hinzufügen, nie umbenennen oder Pflicht machen.

## Befehle

```bash
mise install
mise run install
mise run dev
mise run fix
mise run check
```

`mise run check` ist Format, Oxlint mit anti-slop, Typecheck, dependency-cruiser, Guard und Vitest. Lokal und in CI derselbe Befehl.

## Ablauf pro Phase

Die Phasen stehen in `PLAN.md`. Eine Phase endet mit grünem `mise run check` und einem Haken in der Checkliste derselben Datei. Commits auf Englisch, Conventional Commits (`feat:`, `fix:`, `docs:`). Code und Bezeichner Englisch. Die spätere README und das Dashboard Deutsch. `PLAN.md` bleibt Englisch, damit der Umsetzungsvertrag eine Sprache hat.

Deploy nur mit Henrys Freigabe, aus einem sauberen Worktree des gepushten Commits: `mise run check`, dann `wrangler d1 migrations apply makarra --remote`, dann `wrangler deploy`. Kein Secret auf der Kommandozeile.

## Definition of Done für eine Phase

- [ ] `mise run check` grün.
- [ ] Die Done-Kriterien der Phase in `PLAN.md` sind belegt.
- [ ] Keine gelockerte Regel, keine neue Abhängigkeit ohne ADR.
- [ ] Checkliste in `PLAN.md` aktualisiert.
