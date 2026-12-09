# ADR-020 Native Android-App in `android/`

## Kontext

Makarra läuft auf dem iPhone (`ios/`, ADR-003) und spricht `/api/*` mit einem opaken Bearer-Token. Eine Android-App soll dasselbe Logbuch sein, dazu Wear OS und Health Connect. Die Daten bleiben in D1. Wochen, Bestleistungen, Progression, Muskelvolumen und der Gewichtstrend bleiben Serverfunktionen (`src/domain`).

## Entscheidung

- **Nativ.** Kotlin, Jetpack Compose, Material 3. Kein Kotlin-Multiplatform-UI, kein Flutter, kein React Native. Geteilt wird nur, was Phone und Uhr beide brauchen, und das ist gewöhnliches Kotlin in `:core:model`.
- **Monorepo.** Die App liegt in `android/` dieses Repos, aus demselben Grund wie `ios/` (ADR-003): `openapi.json` und die Modelle ändern sich im selben Diff.
- **Eigenes Gate.** `cd android && ./gradlew check`. Es hängt nicht an `mise.toml` und nicht am Worker-Check, weil der auf Linux ohne Android-SDK laufen muss. Henry hat am 2026-12-06 genau einen Workflow freigegeben, der nur diesen Befehl ausführt ([#174](https://github.com/henrysachs/makarra/issues/174)). Der Plan-PR ändert `.github/**` nicht. `minSdk` 34 hat er am selben Tag bestätigt.
- **Toolchain, gepinnt.** Kotlin 2.5.0, Android Gradle Plugin 9.4.1, Gradle 9.8.1, Compose BOM `2026.12.00`, JDK 21. `compileSdk` 37, weil diese Compose-BOM das verlangt. `targetSdk` 36 auf Phone und Uhr, das ist die Play-Untergrenze vom 31. August 2026 und höher ist erlaubt. `minSdk` 34 auf beiden, also Android 14 und Wear OS 5: Health Connect ist ab dort im System, die separate Health-Connect-App entfällt.
- **Module.** `:core:model` (JVM, Typen und Regeln), `:core:network` (JVM, OkHttp), `:core:data` (Room, DataStore, Token), `:core:health` (Health Connect), `:app`, `:wear`. Keine Feature-Module, keine Convention-Plugins. Versionen nur im Katalog `android/gradle/libs.versions.toml`.
- **DI von Hand.** Ein `AppGraph` in `:app`, ein `WearGraph` in `:wear`. Konstruktoren, keine Annotationen.
- **Zustand.** Unidirektional. Ein ViewModel pro Bildschirm hält `StateFlow`. Die Trainingsregeln sind reine Funktionen auf `WorkoutDraft`.
- **Navigation.** Navigation Compose mit typsicheren Routen über kotlinx.serialization.
- **API-Client handgeschrieben.** OkHttp und kotlinx.serialization. Ein Test liest `openapi.json` und bricht, wenn ein aufgerufener Pfad oder ein Pflichtfeld fehlt. Kein Generator.
- **Abhängigkeiten.** Neue Bibliotheken nur mit einer Zeile in `docs/android/dependencies.md`. Die npm-Liste `docs/dependencies.md` bleibt unberührt.

## Abgelehnt

- **Eigenes Repo.** Zwei Pull Requests pro Vertragsänderung, die Modelle veralten unbemerkt. Dieselbe Ablehnung wie in ADR-003.
- **Feature-Module.** Sechs Module reichen. Jedes weitere Gradle-Projekt ist eine Stelle, an der ein Agent die Abhängigkeit falsch herum zieht.
- **Convention-Plugins.** Vier Android-Blöcke zu wiederholen ist kürzer als ein Build-Logic-Projekt, das Agenten falsch erweitern.
- **Hilt.** Ein Prozess, ein Graph. KSP und Scopes lohnen sich hier nicht.
- **OpenAPI-Generator.** Die Session ist eine `oneOf`, unbekannte Enum-Werte müssen aus Listen fallen, und generierter Code darf nicht von Hand korrigiert werden. iOS hat dasselbe abgelehnt (ADR-003).
- **Ktor oder Retrofit.** OkHttp plus Serialization ist der Client. Eine zweite HTTP-Schicht erklärt nichts.
- **WorkManager in v1.** Die Outbox läuft beim Start und nach dem Training. Ein periodischer Worker ist ein zweiter Scheduler.
- **`minSdk` unter 34.** Health Connect ist dann eine eigene App mit anderen Fristen. Die Nutzerbasis ist klein.

## Folgen

- `android/` ist heute nur `:core:model` plus README-Stubs. Die Phasen in `docs/android/PLAN.md` legen die übrigen Module an.
- `mise run check` bleibt grün, ohne dieses Verzeichnis zu bauen.
- `.github/workflows/android.yml` ist der freigegebene Workflow aus [#174](https://github.com/henrysachs/makarra/issues/174): Temurin 21, dann `cd android && ./gradlew check --stacktrace`. Kein Emulator, kein `mise run check`. `check.yml` bleibt unverändert. Der Job cacht `~/.gradle` über `cache: gradle` des gepinnten `setup-java`, Schlüssel sind die Gradle-Dateien unter `android/` (Henry, 09.12.2026): Maven Central hatte einen Lauf mit 429 abgebrochen.
- Wer `openapi.json` ändert, passt im selben Diff die Kotlin-Modelle an, sobald `:core:network` existiert. Bis dahin gilt der Hinweis in Phase 2 des Android-Plans.
