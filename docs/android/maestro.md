# Lokale Android-Maestro-Regression

Nur lokal, für genau ein verbundenes Gerät (Henry: Pixel 6, Android 17). Keine CI, kein Emulator, keine Cloud, keine Änderung an Release- oder normalem Debug-Verhalten.

## Aufruf

```bash
mise run android-maestro                      # alle Bereiche unter android/maestro/flows/<area>/
mise run android-maestro -- live-set-entry    # nur einen Bereich
mise run android-maestro -- -- live-set-entry # ebenso mit explizitem Trenner
mise run android-maestro -- --help
```

Der Task `mise-tasks/android-maestro` baut `:app:assembleFossMaestro`, prüft APK-ID/Launcher und genau ein Gerät im Zustand `device` und startet `android/scripts/maestro_local.sh`. Voraussetzungen: JDK 21, Android SDK mit `platform-tools/adb` und `build-tools/36.0.0/aapt2`. Maestro muss nicht global installiert sein: der Runner nutzt die gepinnte offizielle Distribution `2.14.0` (SHA-256 `8ec4d45b57d8fe1cabac5063fba93fe8badd1b0768a01918be2c192b28b96500`) aus `${TMPDIR:-/tmp}/makarra-maestro-2.14.0` oder `MAESTRO_BIN`. `MAESTRO_CLI_NO_ANALYTICS=1` ist gesetzt; kein `cloud`, `login` oder Upload.

## Isolierte Test-APK

Build-Typ `maestro` (nur opt-in, Quellen in `app/src/maestro`), Variante `fossMaestro`, App-ID `dev.stammkneipe.makarra.maestro`, Label „Makarra Maestro“. Produktion `dev.stammkneipe.makarra`, Debug und Release bleiben unverändert.

- `MaestroActivity` erbt von `MakarraActivity` und überschreibt nur die neue minimale Graph-Fabrik `createGraph()`. Dadurch laufen echte Shell, Navigation (Heute/Plan/Coach/Fortschritt/Profil), Einstellungen, Katalog, Verlauf und alle echten Composables.
- Der injizierte `AppGraph` nutzt `MaestroApi` (in-process `AppApi`: REST + Messungen + Coach), Room nur im Speicher, `MemoryTokenStore` mit Fixture-Token, `MemoryTrainingPrefs`, `MemoryReminder`, `MemoryEquipmentStore`, `EffectHandler.None`, `NoHealthSink`, `HealthAccess.Unavailable` und `TrackingImport.None`. OkHttp hat zusätzlich einen `DenyNetworkInterceptor`; die APK hat weiterhin keine `INTERNET`-, Health-, Alarm-, Foreground-Service- oder Boot-Berechtigung. `MaestroActivity` ist einzige Activity/Launcher; einziger Provider ist der `FileProvider` mit Authority `dev.stammkneipe.makarra.maestro.files`.
- `AppApi`/`CoachApi` in `:core:network` sind der schmale injizierbare Port; `OkHttpMakarraApi` und `MaestroApi` implementieren ihn. `AppGraph` hat optionale Overrides für API, Draft-Store, feste Uhr, Prefs, Reminder, Ausstattung, Workout-Effekte, Health-Sink/-Access/-Import (Test `AppGraphInjectionTest`).

## Szenen und Bereiche

Jeder Bereich liegt unter `android/maestro/flows/<area>/` und enthält mindestens:

- `scene.json`: überschreibt die deterministische Baseline (alle Felder optional). Die Datei wird per `sourceSets.maestro.assets.srcDir("../maestro/flows")` als Asset `<area>/scene.json` gebündelt.
- eine oder mehrere Flow-YAMLs, die zuerst den gemeinsamen Start-Subflow aufrufen:

```yaml
- runFlow:
    file: ../../subflows/launch.yaml
    env:
      SCENE: <area>
```

`android/maestro/subflows/launch.yaml` startet mit `clearState: true` und übergibt `scene: ${SCENE}` als Intent-Extra (Maestro `launchApp.arguments`). `MaestroActivity` liest `scene` (oder `dev.stammkneipe.makarra.maestro.SCENE`) und lädt `assets/<area>/scene.json`; ohne Szene gilt die Baseline ohne laufenden Draft. `subflows/tab.yaml` (Parameter `TAB`: Heute, Plan, Coach, Fortschritt) und `subflows/history.yaml` (Fortschritt → Verlauf → Kraft) werden geteilt.

Neuen Bereich anlegen: Ordner `android/maestro/flows/<area>/` mit `scene.json` und Flow-YAML(s) anlegen, `SCENE: <area>` im Launch-Subflow setzen, lokal `mise run android-maestro -- <area>` ausführen. Keine Kotlin-Änderung nötig, solange die Szene nur Fixture-Felder überschreibt. Neue API-Aufrufe einer Fläche kommen in `MaestroApi` dazu; unbekannte Aufrufe scheitern absichtlich laut.

### Szene (`scene.json`, Overrides)

Alle Felder optional; weggelassen heißt Baseline. Listen ersetzen die Baseline-Liste vollständig (auch `[]`). Dekodiert mit den Modell-Serializern aus `:core:model`.

```json
{
  "offline": true,
  "draft": {
    "title": "Maestro-Training",
    "exercises": [
      {
        "exerciseId": "bench-press",
        "name": "Bankdrücken",
        "sets": [{ "id": "set-1", "reps": 8, "weightKg": 60.0 }]
      }
    ]
  }
}
```

Weitere Felder: `profile`, `exercises`, `gyms`, `plans`, `templates`, `endurancePlans`, `bodyweight`, `sessions`, `measurements`, `weeks`, `trend`, `progression`, `muscleVolume`, `tokens`, `entitlement`, `equipment`. `offline: true` lässt jede Fake-API-Antwort mit `ApiFailure.Network` scheitern; die Session öffnet dann den Offline-Banner, und die vorab befüllten In-Memory-Spiegel bleiben nutzbar. `draft` legt einen laufenden Live-Workout-Draft an (eine Übung mit Sätzen; `weightKg` null = Körpergewicht, `equipment` optional).

### Baseline-Fixture

`MaestroScenes.baseline()` liefert deterministisch (heute `2026-12-08`): Profil „Henry Maestro“ (Ziel 3, 181 cm, 81,8 kg), fünf Übungen inkl. `equipment_free = true` (Liegestütz, Unterarmstütz) und `false`, zwei Gym-Profile (aktiv „Studio Nord“, „Hotel Gym“), zwei Pläne, zwei Vorlagen, einen Endurance-Plan, zwei Körpergewichtseinträge, einen Bike-Verlaufseintrag, Wochen/Trend/Muskelvolumen, einen Token und `Entitlement.None`.

## Abgedeckte Flows

- `live-set-entry/01-live-set-reps-weight.yaml`: Wiederholungen pro Zeichen (`12`) tippen, Backspace auf `1`; direkter Wechsel zum Gewicht, `60` löschen, weiterer Backspace ohne erfundene `0`; Komma `62,5` pro Zeichen; direkter Wechsel zurück und wieder Gewicht (gespeicherter Wert danach `62.5 kg`); Satz bestätigen; lokal beenden; über `Verlauf → Kraft` den echten gespeicherten Satz `Satz 1: 1 × 62.5 kg` prüfen (`#491/#492`).
- `live-set-entry/02-set-entry-guards.yaml`: maximal 3 Wiederholungsziffern (Feld `123×`, wegen Grenze 100 bleibt `12` gespeichert), 4 ganze Gewichtsziffern und 2 Nachkommastellen (`1234 kg`, `62,59 kg`), überzählige Tasten ignoriert, einzelne Backspaces, leeres Gewicht (`Körper`) ohne versteckte Ziffern/`0`.

## Grenzen (bewusst)

Maestro injiziert ASCII-Ziffern, Komma, Punkt und Backspace als Hardware-Key-Events pro Zeichen (`InputInjector.pressKeyCode`, ca. 75 ms) über den Maestro-Treiber. Es nutzt **nicht Gboard** und erzeugt keine IME-Composing-Region; Gboard-Composing/CommitText, Autokorrektur und Bildschirmtastaturlayout bleiben manuellen bzw. Compose-Tests vorbehalten. Die Accessibility-Hierarchie zeigt im Feld den gerenderten Text samt Einheit (`12×`, `1234 kg`, `Körper`); AOSP-Tastaturtasten sind eigene Knoten. Feld-Assertions ankern deshalb `below: "Bankdrücken · Satz 1"` und vermeiden nackte Ziffern in Negativ-Assertions. Echte Sichtbarkeit ohne Überlauf prüft `SetEntryEditingUiTest.theWholeWeightIsVisible` auf JVM/Robolectric.

## Artefakte

Nur lokal unter `android/build/maestro/<zeitstempel>/` (`debug/` mit Fehler-Screenshots, `test/`, `junit.xml`); nichts wird hochgeladen. Screenshots stammen ausschließlich aus der Test-App `dev.stammkneipe.makarra.maestro`. Die Fail-closed-Zweige prüft `android/scripts/maestro_local_test.sh` ohne Gerät.
