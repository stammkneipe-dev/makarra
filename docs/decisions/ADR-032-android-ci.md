# ADR-032: Android-CI nur bei Android-Änderungen, und schneller

Status: angenommen, 2026-12-14 (Henrys Freigabe für `.github/**` nach Regel 2 in `AGENTS.md`)

## Kontext

`.github/workflows/android.yml` lief bei jedem Pull Request und jedem Push auf `main`, auch wenn nur Worker- oder iOS-Dateien geändert waren. Am 2026-12-14 kostete ein reiner iOS-PR (`fix/testflight-wait-listing`) dadurch 8,5 Minuten Android-Jobs. Der Job `android` (`./gradlew check`) braucht 4 bis 5 Minuten, `foss-reproducible` (zwei Clean-Builds, ADR-026) 9 bis 11 Minuten. Auf `main` gibt es keinen Branch-Protection (geprüft: 404), ein übersprungener Workflow blockiert also nichts.

Was der Android-Build außerhalb von `android/` liest, steht in den Gradle-Dateien: `openapi.json` im Repo-Root ist deklarierter Input des `test`-Tasks in `core/network/build.gradle.kts` (`OpenApiLockTest` liest sie auch als Text). `data/plates-vectors.json` liest `PlatesTest` (`core:model`) per Suche in den Elternverzeichnissen; sie ist kein deklarierter Test-Input, der Pfadfilter muss sie trotzdem kennen, sonst läuft ein reiner Vektor-PR ungeprüft durch. `brand/` liest nur `android/scripts/store_screenshots.py`, das in keinem CI-Job läuft. `fastlane/metadata/` liegt unter `android/` und ist vom `android/**`-Pfad schon erfasst.

## Entscheidung

- **`android.yml` mit Pfadfilter.** `pull_request` und `push` (nur `main`) laufen nur bei `android/**`, `.github/workflows/android.yml`, `openapi.json` und `data/plates-vectors.json`.
- **`foss-reproducible` bekommt einen eigenen Workflow** (`.github/workflows/android-foss-reproducible.yml`), weil Pfadfilter nur auf Workflow-Ebene wirken. Er läuft nur auf Pushes nach `main` und auf PRs, die `android/**` oder die eigene Workflow-Datei ändern. `openapi.json` und `data/plates-vectors.json` sind nur Test-Inputs; `assembleFossRelease` führt keine Tests aus und liest beide nicht. Skript und Job bleiben unverändert (ADR-026).
- **Cache über `gradle/actions/setup-gradle`** (voller Commit-SHA wie alle Actions, `v6.5.0`) statt des Gradle-Cache von `setup-java`. Der Build-Cache von Gradle bleibt über `org.gradle.caching=true` in `android/gradle.properties` aktiv; `setup-gradle` cached das Gradle-User-Home inklusive Build-Cache. Im Foss-Workflow gibt es weiter keinen Cache: das Skript baut absichtlich mit frischem `GRADLE_USER_HOME`, ein restaurierter Cache könnte gar nicht genutzt werden.
- **Configuration-Cache bleibt aus.** Lokal geprüft (2026-12-14, JDK 21, `./gradlew check --configuration-cache`): genau ein Problem, `:app:verifyFossNoGms` kann keine Skript-Referenzen serialisieren, weil seine `doLast`-Closure die Configurations des Skripts einfängt. Einschalten braucht einen cache-kompatiblen Task-Typ (z. B. `buildSrc`); der Leitplanken-Task aus ADR-026 bleibt dafür unverändert.
- **Taskmenge von `check` unverändert.** Dry-Run zeigt 446 Tasks, aber keine Release-Redundanz: Unit-Tests laufen nur als Debug-Varianten (`testPlayDebugUnitTest` und `testFossDebugUnitTest`), Release-Unit-Tests existieren im Graph nicht. Die geteilte `src/test` läuft je Flavor, weil `src/play`, `src/foss` und `src/testPlay` je Flavor anderen Code kompilieren beziehungsweise nur dort getestet werden. Lint liegt je Modul nur in einer Variante vor (`:app` FossDebug, `:wear` PlayDebug, Core-Module Debug). Ktlint prüft Source-Sets überlappend (Main, Debug, Flavor, Release); die Wiederholungen sind Build-Cache-Treffer, und jedes Source-Set (`src/foss`, `src/play` eingeschlossen) hat seine eigene Prüfung. Die Verdrahtung zu streichen riskiert Abdeckung für wenige Sekunden.
- **Concurrency pro Workflow und Ref.** `group: ${{ github.workflow }}-${{ github.ref }}`, `cancel-in-progress` nur für PRs. Pushes auf `main` werden eingereiht statt abgebrochen.

## Abgelehnt

- **`foss-reproducible` per `jobs.if` im selben Workflow filtern.** Es gibt keinen Kontext für geänderte Dateien auf Job-Ebene; nötig wäre ein vorgeschalteter Job mit eigenem Diff-Skript. Der eigene Workflow drückt dieselbe Regel deklarativ aus.
- **Einen der beiden Flavor-Unit-Tests streichen.** `testPlayDebugUnitTest` fährt auch die Tests aus `src/testPlay`; beide Flavors kompilieren unterschiedlichen Main-Code hinter `PhoneWatchLink.Transport`.
- **Configuration-Cache mit `--configuration-cache-problems=warn`.** Mit Problemen wird der Cache-Eintrag verworfen; das wäre derselbe Lauf ohne Nutzen, nur mit Warnlärm.
- **`paths-ignore` statt `paths`.** Eine Allowlist fällt bei neuen Dateitypen sicher aus; wer einen neuen Input außerhalb von `android/` einführt, muss eine Zeile in `android.yml` ergänzen.

## Folgen

- Neu ist `.github/workflows/android-foss-reproducible.yml`; `android.yml` verliert den Job `foss-reproducible`. Der Guard sieht die Änderungen an `.github/**` zusammen mit dieser ADR im selben Diff.
- Ein reiner `openapi.json`- oder `data/plates-vectors.json`-PR fährt den Job `android`, aber nicht `foss-reproducible`. Ein reiner Worker- oder iOS-PR fährt keinen Android-Workflow mehr.
- `docs/android/release.md` und der Kopf von `verify-foss-reproducible.sh` verweisen jetzt auf den neuen Workflow.
- Die deklarierte Input-Lücke bei `data/plates-vectors.json` (`core:model/build.gradle.kts` deklariert sie nicht) bleibt bestehen; der Pfadfilter fängt sie nur für CI ab.
