# ADR-026 Android-Release-Kanäle: Play, F-Droid, GitHub

## Kontext

Die Android-App soll über drei Kanäle ausgeliefert werden: Google Play (später, noch kein Account), F-Droid und GitHub Releases für Obtainium. F-Droid verlangt einen Build ohne proprietäre Google-Abhängigkeiten und veröffentlicht am liebsten reproduzierbare Builds. Der Guard schützt `.github/**`; ein neuer Workflow braucht deshalb eine ADR im selben Diff. AGP 9 hat das Einbetten der Wear-App (`wearApp`) gestrichen, weil Play eingebettete Wear-Apps nicht mehr unterstützt (ADR-021, `docs/android/release.md`).

## Entscheidung

- **Zwei Flavors, ein Code.** Product Flavors `play` und `foss` auf der Dimension `distribution` in `:app`. Der Wear-Data-Layer-Code (Play Services) liegt nur in `src/play` und als `playImplementation`; `src/foss` liefert einen No-Op-Transport hinter `PhoneWatchLink.Transport`. Geteilter Code kennt keine `com.google.android.gms`-Typen. `:wear` existiert nur als `play`-Flavor und wird ein eigenes Play-Bundle, kein eingebettetes APK.
- **Foss ist GMS-frei, erzwungen.** `:app:verifyFossNoGms` läuft in `check` und bricht, sobald `fossDebugRuntimeClasspath` oder `fossReleaseRuntimeClasspath` ein `com.google.android.gms`-, Firebase- oder `play-services-*`-Modul auflöst. Health Connect (`androidx.health.connect`, Apache-2.0) bleibt in beiden Flavors: ab `minSdk` 34 ist der Dienst Teil von Android und braucht keine Play Services.
- **Signing nur aus der Umgebung.** Release-Signierung ausschließlich über `MAKARRA_KEYSTORE_PATH`, `MAKARRA_KEYSTORE_PASSWORD`, `MAKARRA_KEY_ALIAS` und `MAKARRA_KEY_PASSWORD`. Alle vier gesetzt: signiert. Keine gesetzt: unsigned. Teilweise gesetzt: Build-Fehler, damit ein halb gesetztes CI-Secret nie still unsigned ausliefert. Keys und Passwörter landen nie im Repo. Der CI-Workflow nutzt exakt diese Secret-Namen, der Keystore als `MAKARRA_KEYSTORE_BASE64`.
- **Version deterministisch und gleich.** `versionName`/`versionCode` kommen aus einer Stelle im Root-Build (`-Pmakarra.versionName`, Default `0.1.0`; Code abgeleitet als `major*10000 + minor*100 + patch`), ohne Zeitstempel und ohne Git-Abfrage, identisch für Phone und Wear.
- **Reproduzierbarer Foss-Build, F-Droid shippt unseren Key.** Gepinnte Toolchain (JDK-21-Toolchain, AGP/Kotlin/Gradle im Katalog bzw. Wrapper, `buildToolsVersion` 36.0.0). Für `foss` sind VCS-Info, Dependency-Metadaten (`dependenciesInfo`) und die ArtProfile-Baseline-Profile abgeschaltet; `android/scripts/verify-foss-reproducible.sh` vergleicht zwei Clean-Builds byteweise. Darauf baut das F-Droid-Modell: `Binaries:` in fdroiddata zeigt auf die signierte Foss-APK des GitHub Release, `AllowedAPKSigningKeys` pinnt unseren Zertifikats-Fingerprint `4d84c2ad92579fdab2a031a8a90bcfb8c5c4da8251f9cd7eb0f77b47681cd29b`. F-Droid veröffentlicht diese APK mit unserem Signature-Key nur nach bytegleichem Rebuild (Signature-Copy per apksigcopier), statt selbst zu signieren.
- **GitHub Releases für Obtainium.** Der Workflow löst nur auf Tags `android-v*` aus, baut signierte `foss`- und `play`-APKs und hängt sie mit Kanalnamen (`makarra-<version>-foss.apk`, `makarra-<version>-play.apk`, dazu `SHA256SUMS.txt`) an das Release. Obtainium filtert per Regex auf genau einen Kanal. Die Play-AABs bleiben Workflow-Artefakte; es gibt keinen Play-Upload aus CI.
- **Play später.** Account, Listing, Closed Test (12 Tester, 14 Tage), Data Safety und die Health-/Exact-Alarm-Deklarationen folgen, wenn der Account existiert. Die Aufgabenliste steht in `docs/android/release.md`. Bis dahin bleibt der Upload-Key beim Operator.

## Abgelehnt

- **Ein Build für alle Kanäle.** GMS im selben APK schließt F-Droid aus; ein F-Droid-Key auf dem Play-Build macht Updates aus Play unmöglich.
- **F-Droid signiert selbst.** Dann laufen GitHub-, F-Droid- und spätere Play-Installationen auf drei Keys; jeder Kanalwechsel ist eine Neuinstallation. Mit reproduzierbarem Build bleibt der Operator-Key der eine Key für GitHub und F-Droid.
- **Keystore im Repo oder als Datei in CI.** Ein committeter Key ist ein veröffentlichter Key.
- **Version aus Zeitstempel oder Git-Zustand.** Nicht reproduzierbar und von der Maschine abhängig.
- **Play-Upload aus CI jetzt.** Es gibt noch keinen Account; der Workflow bleibt beim Bauen und Anhängen an GitHub Releases.

## Folgen

- Neu ist nur `.github/workflows/android-release.yml` (Tag-Trigger `android-v*`, `contents: write` nur für die Release-Erstellung). Bestehende Workflows und `mise.toml` bleiben unberührt; ADR-020s Freigabe „genau ein Workflow" ist durch diese ADR ersetzt.
- `check` fährt jetzt beide Flavors (Tests und Lint), wird also schwerer. Task-Namen tragen den Flavor, z. B. `testPlayDebugUnitTest`.
- Kanalwechsel auf einem Gerät heißt deinstallieren, weil die Keys je Kanal verschieden sind (F-Droid/Play installieren später eigene Keys).
- Für die F-Droid-Einreichung fehlen noch die Lizenz-Entscheidung für das Repo (es hat keine `LICENSE`) und ein echtes App-Icon statt des System-Platzhalters; beides ist in `docs/android/release.md` als offen markiert.
