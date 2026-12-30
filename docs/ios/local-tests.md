# Lokale iOS-Tests

Voraussetzungen: Xcode mit der passenden Simulator-Runtime und XcodeGen. Das vollständige Gate braucht iOS und watchOS. Alle Befehle starten im Repo-Stamm.

## Während der Entwicklung

Wähle die betroffene Suite. Jeder Aufruf erzeugt das Xcode-Projekt und nutzt den inkrementellen Build im eigenen Worktree.

```bash
ios/scripts/simulator_tests.py Makarra -only-testing:MakarraTests/ProjectTests
ios/scripts/simulator_tests.py MakarraWatch
ios/scripts/a11y.sh -only-testing:MakarraUITests/AccessibilityAuditTests/testLogin
```

`Makarra` prüft auch die String-Kataloge nach dem Build. Mit `ios/scripts/a11y.sh -only-testing:MakarraUITests/AccessibilityAuditTests` laufen alle Audits. Ohne Filter führt `a11y.sh` das gesamte Target `MakarraUITests` aus. Die Dauer hängt von der Anzahl der Tests und der Last auf dem Mac ab.

`mise run ios-ui` prüft die Navigation zusätzlich auf einem schmalen iPhone im Dunkelmodus. Für Hardware verwende ausschließlich den [isolierten Test-Host](device-tests.md).

## Vor dem Abschluss

1. Starte `ios/scripts/check.sh` ohne Filter. Das Gate führt `Makarra`, `strings-sync.sh --check`, `MakarraWatch` und alle `MakarraUITests` nacheinander aus.
2. Prüfe den Exitcode und die Zusammenfassung jeder Suite. Sichere bei Fehlern das Log und das Ergebnisbündel.
3. Führe `mise run check` auf dem fertigen Stand aus. Das Repo-Gate läuft getrennt vom iOS-Gate.
4. Lösche nach Abschluss nur die eigenen Build-Artefakte und Simulatoren.

## Ergebnisse und Laufzeit

Jeder Testlauf schreibt nach `ios/build/tests-*/`. Die Ausgabe nennt das Verzeichnis und den Befehl für das laufende Log. Der nächste Lauf überschreibt keine `.xcresult`-Dateien. Die Simulator-Suiten einschließlich `mise run ios-ui` teilen sich `ios/build/DerivedData` für inkrementelle Builds und `.stringsdata`. Im selben Worktree sperren sich Gate, Einzeltests, Navigation und Gerätetests gegenseitig. Starte währenddessen weder `xcodegen` noch einen manuellen Build dort.

| Grenze für `xcodebuild test` | Variable                     | Sekunden |
| ---------------------------- | ---------------------------- | -------: |
| iOS-Unit-Tests               | `MAKARRA_IOS_TIMEOUT`        |      900 |
| watchOS-Unit-Tests           | `MAKARRA_WATCH_TIMEOUT`      |      900 |
| Simulator-UI und Navigation  | `MAKARRA_UI_TIMEOUT`         |     3600 |
| Test-iPhone                  | `MAKARRA_DEVICE_TIMEOUT`     |     3600 |
| Keine neue Logausgabe        | `MAKARRA_XCODE_IDLE_TIMEOUT` |      360 |

Bei Exit 124: Prüfe die letzte Build- oder Testzeile und den freien Platz. Wenn ein bekannter langsamer Schritt mehr Zeit braucht, setze die jeweilige Variable einmalig auf eine höhere positive Sekundenzahl. Ein Timeout ist ein fehlgeschlagener Lauf. Wiederhole nach der Diagnose das vollständige Gate.

## Simulatoren

Standardmäßig erstellt der Runner eigene Simulatoren, verwendet für beide iOS-Suiten dieselbe UDID und löscht die selbst erstellten temporären Geräte beim Beenden. Er signalisiert bei Abbruch nur die eigene `xcodebuild`-Prozessgruppe.

Für wiederholte Einzeltests kannst du mit `MAKARRA_SIMULATOR` oder `MAKARRA_WATCH_SIMULATOR` einen eigenen, eindeutig benannten Simulator wiederverwenden. Bei der Erstellung wählen `MAKARRA_SIMULATOR_TYPE` und `MAKARRA_WATCH_SIMULATOR_TYPE` den Gerätetyp. Angegebene Namen bleiben erhalten. Verwende nie einen fremden Simulator. Fahre eigene benannte Geräte am Ende per UDID herunter und lösche sie. Keine globalen `simctl`- oder `killall`-Befehle.
