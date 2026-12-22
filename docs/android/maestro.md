# Lokale Android-Maestro-Regression

Nur lokal, für genau ein verbundenes Gerät (Henry: Pixel 6, Android 17). Keine CI, kein Emulator, keine Cloud, keine Änderung an der Produktions-App.

## Aufruf

```bash
mise run android-maestro
mise run android-maestro -- --help
```

Der Task `android-maestro` liegt als lokale Datei unter `mise-tasks/android-maestro`; `mise.toml` bleibt unangetastet. Er baut `:app:assembleFossMaestro`, prüft die APK und startet dann `android/scripts/maestro_local.sh`.

Voraussetzungen: JDK 21 (`JAVA_HOME` oder mise-Temurin-21), Android SDK mit `platform-tools/adb` und `build-tools/36.0.0/aapt2`. Maestro muss nicht global installiert sein: der Runner lädt die gepinnte offizielle Distribution `2.14.0` (SHA-256 `8ec4d45b57d8fe1cabac5063fba93fe8badd1b0768a01918be2c192b28b96500`) nach `${TMPDIR:-/tmp}/makarra-maestro-2.14.0`, prüft die Prüfsumme und installiert nichts global. Alternativ kann `MAESTRO_BIN` auf ein vorhandenes Binary zeigen. `MAESTRO_CLI_NO_ANALYTICS=1` ist gesetzt; der Lauf nutzt nur `maestro test` lokal, nie `cloud`, `login` oder Uploads.

## Isolierte Test-APK

Build-Typ `maestro` (nur opt-in, `src/maestro/`), Variante `fossMaestro`, App-ID `dev.stammkneipe.makarra.maestro`. Die Produktions-App `dev.stammkneipe.makarra` und der normale Debug-Build bleiben unverändert.

- `src/maestro/AndroidManifest.xml` entfernt `.MakarraActivity`, `HealthRationaleActivity`, Workout-Service, Alarme und Widget-Receiver, außerdem alle von Bibliotheken eingezogenen Komponenten (u. a. den exportierten Health-Connect-SDK-Service, WorkManager, Glance, Room, ProfileInstaller, androidx.startup) sowie Internet-, Health-, Foreground-Service-, Alarm-, Boot-, Wake-Lock- und Netzwerkstatus-Berechtigungen. `POST_NOTIFICATIONS` bleibt nur als Manifestdeklaration für gemeinsamen Hauptcode; `MaestroActivity` fragt sie nie an und postet nie. Einziger Launcher und einzige Activity ist `dev.stammkneipe.makarra.maestro.MaestroActivity`; einziger Provider ist der `FileProvider` mit der aus der App-ID abgeleiteten, getrennten Authority `dev.stammkneipe.makarra.maestro.files` (keine Kollision mit Produktion).
- `MaestroActivity` rendert den echten `KraftScreen` / `LiveWorkoutScreen` mit echtem `LiveWorkoutViewModel` und `DefaultWorkoutReducer`, aber mit frischem In-Memory-`DraftStore`, fester Uhr (`2026-12-08T18:00:00Z`), festem Datum und deutschem Locale. Kein `AppGraph`, kein Login, kein Token, kein Netz, kein Room, kein Health Connect. Der lokale `MaestroFinisher` führt `Finish` auf dem Reducer aus, hält den `NewStrengthSession`-Body als Beleg fest und speichert nichts.
- Fixture: ein offener Satz `Bankdrücken`, `8×`, `60 kg`.

Der Runner bricht vor jedem Gerätezugriff ab bei falscher App-ID/Launcher-Activity, fehlendem nutzbarem Gerät, mehr als einem Gerät im Zustand `device` oder nicht ladbarer APK. Er installiert ausschließlich die geprüfte Test-APK mit `adb install -r`; die Produktions-App wird nicht berührt. Die Fail-closed-Zweige lassen sich ohne Gerät prüfen: `android/scripts/maestro_local_test.sh` (falsche App-ID, fehlendes/unautorisiertes/mehrdeutiges Gerät, Happy Path mit Stubs).

## Abgedeckt (#491/#492)

- `01-live-set-reps-weight.yaml`: Wiederholungen pro Zeichen tippen (`12`), einmal Backspace auf `1`; direkter Wechsel zum Gewicht, `60` löschen, weiterer Backspace auf leer lässt `Körper` und erfindet keine `0`; Komma-Dezimal `62,5` pro Zeichen (Feld `62,5 kg`, Zeile formatiert `62.5 kg`); direkter Wechsel zurück zu Wiederholungen und wieder Gewicht (Feld danach `62.5 kg` aus `WeightText.exact`); Satz bestätigen; Zeile zeigt `1×` und `62.5 kg`; Training lokal beenden; Beleg prüft den tatsächlichen Post-Body `reps=1 kg=62.5`.
- `02-set-entry-guards.yaml`: maximal 3 Wiederholungsziffern, überzählige Taste wird ganz ignoriert (Feld zeigt `123×`, gespeichert bleibt wegen Obergrenze 100 der Wert `12`); 4 ganze Gewichtsziffern und 2 Nachkommastellen (`1234 kg`, `62,59 kg`), überzählige Tasten werden ignoriert; einzelne Backspaces löschen genau ein Zeichen; nach vier Backspaces ist das Gewicht leer (`Körper`), weitere Backspaces zeigen keine versteckten Ziffern und keine `0`.

## Grenzen (bewusst)

Maestro injiziert ASCII-Ziffern, Komma, Punkt und Backspace auf Android als Hardware-Key-Events pro Zeichen (`InputInjector.pressKeyCode`, ca. 75 ms Abstand) über den Maestro-Treiber. Es verwendet **nicht Gboard** und erzeugt keine IME-Composing-Region. Damit prüft die Suite weiterhin den pro-Tasten-Pfad von `BasicTextField`, Filter-/Shape-Grenzen, Backspace, direkten Feldwechsel, Bestätigen und den gespeicherten Post-Body. Nicht abgedeckt sind Gboard-spezifisches Composing/CommitText, Autokorrektur, Tastaturlayout der Bildschirmtastatur und der ursprüngliche Gboard-Desync (Compose-Instrumentierung bzw. manueller Gboard-Test bleiben nötig). Die Flow-Assertions prüfen Semantik-Text; echte Sichtbarkeit ohne Überlauf (keine versteckten Ziffern) prüft zusätzlich `SetEntryEditingUiTest.theWholeWeightIsVisible` auf JVM/Robolectric. Die Accessibility-Hierarchie des Feldes enthält den gerenderten Text samt Einheit (`12×`, `1234 kg`, `Körper`), und AOSP-Tastaturtasten sind eigene Knoten; Feld-Assertions nutzen deshalb den Editor-Titel als `below`-Anker und vermeiden nackte Ziffern in Negativ-Assertions.

## Artefakte

Nur lokal unter `android/build/maestro/<zeitstempel>/` (`debug/` mit Fehler-Screenshots, `test/`, `junit.xml`); nichts wird hochgeladen. Screenshots stammen ausschließlich aus der Test-App `dev.stammkneipe.makarra.maestro`.
