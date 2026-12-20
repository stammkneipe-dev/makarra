# iOS-App — Plan & Design

Status: Ursprünglicher Plan vom 30.11.2026, seitdem an die ausgelieferte App angeglichen (#135). Bei Widerspruch gelten die ADRs und der Code in `ios/`: Login nach [ADR-004](../decisions/ADR-004-app-login.md) und [ADR-015](../decisions/ADR-015-ory-identity.md), Gate und Projekt nach [ADR-003](../decisions/ADR-003-ios-client.md), Teilen nach [ADR-007](../decisions/ADR-007-workout-photo-share.md), Watch nach [ADR-014](../decisions/ADR-014-watch-workouts.md). Targets stehen in `ios/project.yml`: App `Makarra`, Extension `MakarraWidgets`, Watch-App `MakarraWatch`, dazu die Testbundles. Die Login-Varianten in Abschnitt 2 sind Geschichte; Keychain, `401`-Verhalten und Abmelden gelten weiter, das Einfügen eines Tokens nur noch als Rückfall „Mit API-Token anmelden".

Vertrag für diesen Plan sind `PLAN.md`, `docs/decisions/ADR-002-oidc-multi-user.md` und `openapi.json`. Die App spricht ausschließlich `/api/*` mit einem per-user Bearer-Token; alles andere (OIDC, Dashboard-HTML, Cookies) bleibt Sache des Browsers.

Design-Tabellen (Farben, Typo, Spacing, Symbole, Motion) stehen kompakt in [design-tokens.md](design-tokens.md). Dieser Text hier ist die narrative Quelle; bei Widerspruch gilt dieser.

## 1. Produktbild

Die App ist Henrys Trainingslogbuch am iPhone: ein Blick zeigt, ob das Kraft-Ziel der Woche erreicht ist, wie die letzten acht Wochen liefen, wohin das Körpergewicht driftet und was zuletzt geleistet wurde. Sie liest dieselben `/api/*`-Daten, die auch der Coach-Bot sieht — ein Cloudflare-Worker auf `makarra.stammkneipe.dev`, D1 dahinter — und meldet sich mit einem persönlichen API-Token aus dem Schlüsselbund an. Neue Sessions und Wiegungen erfasst Henry unterwegs selbst oder lässt sie den Bot schreiben; die App zeigt beides nach dem nächsten Laden. Ohne Netz funktioniert das laufende Training, und die zuletzt geladenen Daten bleiben lesbar (Abschnitt 4, „Offline").

## 2. Auth-Strategie für native

Abgelöst durch ADR-004: Die App meldet sich über `ASWebAuthenticationSession` an und tauscht einen einmaligen Code gegen einen Token mit `source = app`. Die Varianten unten sind die Abwägung vom 30.11.2026. Keychain, `401`-Verhalten und Abmelden gelten weiter.

Fest steht aus ADR-002: OIDC-Login ist ein Browser-Flow (HttpOnly `ft_session`-Cookie, Cloudflare Access davor), API-Tokens sind opake per-user Bearer-Werte (`ft_…`, einmalig angezeigt, serverseitig nur SHA-256). Die App bekommt das Cookie nie zu sehen. Drei Optionen:

### (a) ASWebAuthenticationSession + bestehender OIDC-Flow + Custom-URL-Scheme

Öffnet den OIDC-Flow im System-Webview; nach dem Callback müsste der Worker auf ein URL-Scheme (`makarra://callback`) umleiten und dabei etwas an die App übergeben. Das Cookie nützt der App nichts — der Worker bräuchte eine neue Route, die aus der Browser-Session einen kurzlebigen Code mintet, und eine zweite, die den Code gegen ein API-Token tauscht. Das ist echte Backend-Arbeit (neue Endpoints, neue Missbrauchsfläche), plus Scheme-Hijacking-Risiko ohne Universal Links. Möglich, aber nicht im aktuellen Vertrag.

### (b) Web-Login + Token minten + in die App einfügen

Henry meldet sich im Browser an (der normale OIDC-Flow), legt im Dashboard einen Token an (`POST /tokens` bzw. `POST /api/tokens`, Wert wird genau einmal angezeigt), kopiert ihn und fügt ihn in der App ein. Null Backend-Änderung; die App ist einfach ein weiterer Token-Client wie der Coach-Bot — genau das Datenmodell, das ADR-002 gebaut hat.

### (c) Nur direkte Token-Eingabe

Die App zeigt nur ein Eingabefeld, wie man an einen Token kommt, ist Henrys Problem. Identische Technik wie (b), aber ohne geführten Fluss: erster Start ohne Erklärung, jede Unterstützung endet bei „Token besorgen Sie irgendwo".

### Empfehlung: (b), ausgebaut zum geführten Erst-Login

(b) mit (c) als Fallback-Feld. Der exakte Flow:

1. Erster Start: Willkommensansicht (deutsch), ein Button „Anmeldung im Browser öffnen" → `openURL` mit `https://makarra.stammkneipe.dev/login` (bewusst der externe Browser, nicht eingebettet: Access-Cookies bleiben in Henrys Safari persistent, nicht im Wegwerf-Webview der App).
2. Henry meldet sich per Cloudflare Access an, öffnet im Dashboard den Abschnitt API-Token, legt einen Token an (Vorschlag für den Namen: `iPhone`) und kopiert den einmalig angezeigten Wert.
3. Zurück in der App: Paste-Feld; iOS bietet die Standard-Einfügen-Aktion an. Alternativ tippt Henry manuell.
4. Die App prüft den Token mit `GET /api/profile`: `200` → speichern, `401` → Fehlermeldung „Token ungültig oder widerrufen" und erneut.
5. Ab hier trägt jeder Request `Authorization: Bearer <token>`.

**Keychain-Speicherung:** `kSecClassGenericPassword`, service `dev.stammkneipe.makarra.token`, account `default`, `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, `kSecAttrSynchronizable = false`. Der Token liegt nie in `UserDefaults`, nie in Dateien der App, nie in Logs. Jeder `401` aus `/api/*` löscht den Token aus der Keychain und stellt die App auf die Willkommensansicht zurück (Nachricht: „Token ungültig oder widerrufen — neu anmelden").

**Abmelden/Widerruf, auf das Backend gemappt:**

| Backend-Aktion                                                                 | App-Verhalten                                                                                                                                                                                  |
| ------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `POST /logout` (Cookie-Session)                                                | Irrelevant für die App — sie hat nie ein Cookie.                                                                                                                                               |
| Token anlegen (`POST /api/tokens`, einmalige Anzeige)                          | Schritt 2 des Erst-Logins.                                                                                                                                                                     |
| Token widerrufen (`DELETE /api/tokens/:id`, `POST /tokens/:id/revoke`)         | Einstellungen → API-Token → „widerrufen". Die App ruft `DELETE /api/tokens/:id` auf, sobald sie die eigene Token-Id kennt (siehe offene Frage 1); bis dahin verlinkt der Button ins Dashboard. |
| `DELETE /api/account` (E-Mail-Bestätigung, Kaskade inkl. des benutzten Tokens) | Einstellungen → Konto → „Konto löschen": ConfirmationDialog mit E-Mail-Eingabe, dann `DELETE /api/account` mit `{"email": …}`; danach Keychain leeren, zurück zur Willkommensansicht.          |

„Abmelden" in der App heißt also: Token aus der Keychain löschen (dieses Gerät vergisst), optional sofort widerrufen (Token stirbt serverseitig). App und Bot bekommen getrennte Tokens, damit „Abmelden nur lokal" nie versehentlich den Bot mit rauswirft.

## 3. Optik

Eigene Handschrift statt „clean & modern": **„Makarra"** — ein Analog-Logbuch im Kraftraum. Hellmodus ist warmes Papier (Logbuchseite), Dunkelmodus ist Kreide auf schwarzem Eisen (Kraftstationstafel). Keine Schatten, keine Verläufe: Karten sind flache Flächen mit Haarlinie. Liquid Glass (iOS 26) gibt es nur für Bedienelemente, nie für Karten oder Listen: Buttons mit `.glass` und `.glassProminent`, die schwebenden Leisten im Live-Training (`GlassEffectContainer`, `.glassEffect`) und die Steuerung im Teilen-Editor. Inhalte bleiben Papier, Kontrast kommt aus Typo und drei Signal-Farben, eine pro Datenwelt — Signalorange für **Kraft**, Voltgrün für **Rad**, Stahlblau für **Gewicht**. Kennzahlen stehen in SF Pro **Rounded**, Text in SF Pro Text — die gerundeten Ziffern sind das typografische Markenzeichen der App.

### Farbpalette (semantisch, Hell/Dunkel)

Vollständige Tabelle mit Verwendung in [design-tokens.md](design-tokens.md). Kurz: `paper`, `surface`, `ink`, `inkSecondary`, `inkTertiary`, `hairline`, plus pro Akzent eine Haupt- und eine Weichfläche: `kraft` `#D9481C`/`#FF6A3D`, `rad` `#4E7D1A`/`#C6F03C`, `stahl` `#35698F`/`#7FB2D9` und `danger` für destruktive Aktionen. Regel: Akzentfarben nur für Flächen ab 17 pt fett, Grafiken und Badges — nie für Fließtext.

### Typo, Spacing, Radien, Motion

- **Typo:** SF Pro; alle Kennzahlen zusätzlich SF Pro Rounded mit `tabular`-Ziffern. Rollen: `display` 40 (Wochen-Zähler, Gewicht-Hauptzahl), `title` 28, `sectionHead` 20, `metric` 28 Rounded, `body` 17, `callout` 16, `subhead` 15 (inkSecondary), `footnote` 13 (Badges), `caption` 12 (Metadaten). Tabelle in design-tokens.md.
- **Spacing:** 4-pt-Raster. Screen-Rand 20, Karten-Innenpolster 16, Karten-Abstand 12, Abschnitts-Abstand 24, Zeilen-Innenabstand 8.
- **Radien:** Karte 16, Control 12, Badge/Chip 8, Chart-Balken 3.
- **Karten:** `surface`-Fläche, 1-pt-`hairline`-Stroke, kein Schatten.
- **Motion:** Standard-Spring (`response 0.35, dampingFraction 0.85`); Ring füllt sich beim Erscheinen (0,6 s easeOut), Balken wachsen gestaffelt auf (0,4 s, 0,03 s Stagger), Zahlenwechsel mit `.numericText()`. Haptik: `.success` nach gespeicherter Session/Wiegung, `.warning` bei 401. Keine Parallax, kein Blur außer dem Systemglas der Bedienelemente.

### Struktur: vier Tabs

Die Navigation organisiert dieselben Daten in vier gleichwertigen Zielen: **Heute | Plan | Coach | Fortschritt**. **Heute** ist der bisherige Kraft-Start: laufendes Training zuerst, sonst heutige Einheiten, spontane Starts („Freies Training", „Muskelgruppen") und der Wochenring. **Plan** zeigt die Woche mit Datum und Wochentagen, Tagesauswahl, Plänen, Programmen, Vorlagen und dem Planen-Sheet. **Coach** ist der bestehende Chat als Tab-Wurzel: kein modaler Plus-Button und kein wirkungsloses „Schließen"; Entwurf, Antwort und offene Karte überleben den Tabwechsel. **Fortschritt** bündelt **Übersicht | Verlauf | Körper**: die bisherigen Statistiken, die vollständige Trainingshistorie und alle Tracker. Das Profil sitzt oben rechts auf den Hauptseiten statt in einem fünften Tab; darin liegen Kennzahlen, letzte Trainings und die Einstellungen. Alte Ziele bleiben kompatibel: Kraft → Heute, Tracking → Fortschritt/Körper, Verlauf → Fortschritt/Verlauf, Einstellungen → Profil/Einstellungen. Die folgenden Abschnitte beschreiben weiterhin die einzelnen Oberflächen.

| Tab                   | Sektionen aus dem Dashboard                          | Datenquelle                                                                                          |
| --------------------- | ---------------------------------------------------- | ---------------------------------------------------------------------------------------------------- |
| **Kraft**             | Wochenziel, letzte 8 Wochen, Stärke-Progression      | `GET /api/stats/weeks`, `GET /api/exercises/:id/progression`, `GET /api/exercises/:id/personal-best` |
| **Tracking: Rad**     | Rad-Fahrten (Zwift): Woche, Liste, Wochenpunkte      | `GET /api/sessions?type=bike`, `/api/stats/weeks` (bike_sessions)                                    |
| **Tracking: Gewicht** | Körpergewicht-Trend + Wiegungen                      | `GET /api/bodyweight/trend?weeks=`, `GET /api/bodyweight`                                            |
| **Verlauf**           | Recent sessions, beide Typen, Filter Alle/Kraft/Rad  | `GET /api/sessions?limit=&type=&before=`                                                             |
| **Einstellungen**     | API-Token, Konto (Profil, Export, Löschen, Abmelden) | `GET/PATCH /api/profile`, `GET /api/tokens`                                                          |

Tab-Symbole: `dumbbell`, `chart.line.uptrend.xyaxis`, `list.bullet.rectangle`, `gearshape` (aktiv `.fill` wo vorhanden).

### Screens, konkret genug für SwiftUI

**Kraft (Startpunkt der App).** Scrollansicht, oben `title` „Kraft". (1) **Wochenring**: 120x120, 10-pt-Track in `hairline`, Fortschritt in `kraft`, Start oben, im Uhrzeigersinn; Zentrum `display` „2/3" Rounded-tabular, darunter `subhead` „Kraft diese Woche". Bei `metTarget`: Ring voll, darunter `footnote` „Ziel erreicht" in `kraft`. Daneben der **Rad-Chip**: `bicycle.fill` in `rad` + Zahl der Fahrten diese Woche (`metric` klein). (2) **Karte „Letzte 8 Wochen"**: Swift-Charts-`BarMark` (x: Wochenstart als Datum, y: `strength_sessions`), Höhe ~120, `kraft`, aktuelle Woche voll gedeckt, vergangene bei 45 % Opacity; `RuleMark` beim Zielwert, gestrichelt 1-pt `inkSecondary`, Beschriftung „Ziel 3" `caption`; Achsen ausgeblendet bis auf KW-Ziffern (`caption` `inkTertiary`) unter den Balken; Auswahl per Drag mit Datum+Zahl als Overlay. Rad-Fahrten als Punktreihe (max. 3 Punkte a 4 pt in `rad`) unter jedem Balken — manuell gerendert, nicht als zweite Chart-Serie. (3) **Progressionskarte**: `sectionHead` „Progression" + `Menu` zur Übungswahl (Katalog aus `GET /api/exercises`, nach `muscle_group` gruppiert). Chart Höhe 140: `LineMark`+`PointMark` über `performed_on` (letzte 12 Sessions), y = schwerster Satz `weight_kg`; `PointMark` `kraft`, 8 pt; reps des Satzes als `annotation(position: .top)` in `footnote`. y-Achse kurz (`footnote`), x-Achse 3-4 Monats-Ticks. Darunter die **Vorschlagszeile** auf `kraftSoft`, Radius 12: Icon + Text je `kind` — `no_history` „Noch keine Sätze — Start: 3x8, Gewicht frei", `add_weight` „+2,5 kg bei 3x8" (`arrow.up.right`), `add_reps` „Gleiches Gewicht, +1 WH bis 12" (`arrow.up`), `repeat` „Letzte Sätze wiederholen" (`arrow.uturn.backward`). Tap öffnet den Session-Editor mit diesen Sätzen vorbelegt. (4) darunter kompakt die **Personal-Best-Zeile** derselben Übung: `metric` bestes Gewicht + `caption` Datum.

**Rad.** `title` „Rad". Oben Kartenzeile: zwei `metric`-Werte — Fahrten diese Woche (aus `weeks`) und Minuten diese Woche (lokal aus der Session-Liste gesammelt). Dann die Wochenpunkte-Reihe wie auf dem Kraft-Tab, aber in `rad`. Dann `List` der Fahrten: **Fahrtenzeile** — links `footnote` Datum, Badge `RAD` (`radSoft`/`rad`), rechts `subhead` „62 min · 28,4 km · 640 kcal" (leere Felder entfallen). Tap → Detail mit `duration_min`, `distance_km`, `kcal`, `notes`. Erfassen-Button (`bicycle.fill`, Toolbar) → Sheet „Neue Fahrt": Datum (heute), `duration_min` Pflicht, `distance_km`, `kcal`, Notiz → `POST /api/sessions` mit `client_request_id`.

**Gewicht.** `title` „Gewicht". Oben **Trendkarte**: `LineMark` 2-pt `stahl` über `measured_on` (Standardfenster 26 Wochen), `AreaMark` `stahl`→transparenter Verlauf nach unten, letzter Punkt 8 pt mit `annotation` „84,2 kg" (`metric` Rounded). Darunter Zeile: `window_delta_kg` und `slope_kg_per_week` als Chips (`caption`), z. B. „+1,2 kg im Fenster · ca. +0,1 kg/Woche" — neutral in `inkSecondary`, keine Bewertung durch die App. Dann `List` der **Wiegezeilen**: `footnote` Datum links, `body` „84,2 kg" tabular, `subhead` Notiz rechts; Swipe-to-delete → `DELETE /api/bodyweight/:id`. Toolbar `scalemass.fill` → Sheet „Wiegen": Zahlentastatur, Datum (Default heute), Notiz; `409` (Datum existiert) → Alert mit „Bearbeiten"-Option zur bestehenden Zeile.

**Verlauf.** `List` aller Sessions, oben `Segmented` Alle/Kraft/Rad (mappt auf `?type=`). **Sessionzeile**: links `footnote` Datum + Badge `KRAFT` (`kraftSoft`/`kraft`) bzw. `RAD`; rechts für Kraft `subhead` Übungsnamen (eine Zeile, Ellipse: „Bankdrücken · Kniebeuge · Rudern"), für Rad die min/km/kcal-Zeile. Tap → Detail: Metadaten, Sätze als Tabelle (`caption` Satznummer, reps x kg tabular), `notes`; Rad entsprechend. Leere Abschnitte sagen „Noch nichts geloggt" — wie im Dashboard.

**Einstellungen.** Gruppen: (1) **Profil**: `display_name`, `height_cm`, `weekly_strength_target` als Stepper 1-14 → `PATCH /api/profile`. (2) **API-Token**: `List` aus `GET /api/tokens` — `body` Name, `caption` angelegt/zuletzt genutzt, widerrufene durchgestrichen mit `footnote` „widerrufen"; Zeilen-Swipe ruft `DELETE /api/tokens/:id`; Button „Neuen Token im Browser anlegen" öffnet das Dashboard. Hinweiszeile, dass App und Bot getrennte Tokens bekommen. (3) **Konto**: Export-Link (öffnet `GET /export` im Browser; die Seite nutzt das Session-Cookie, `GET /api/export` bräuchte den Bearer-Token), „Konto löschen" destruktiv (`danger`) mit E-Mail-Bestätigung, „Abmelden" (nur lokal). Oben der Zugangsstatus: „Angemeldet als <display_name> (<email>)" aus `GET /api/profile`.

**Session-Editor (Kraft)**, als Sheet von Kraft/Verlauf: `title` „Neue Session", Datum (`DatePicker` compact, Default heute). Pro Übung eine `Section`: Übungswahl als `Menu` mit Suchfeld (Katalog, nach Muskelgruppe), darunter Satz-Zeilen (`footnote` „Satz 1", `reps`-Stepper 1-100, `weight_kg`-Feld Decimal-Pad mit ±2,5-Quick-Buttons), „+ Satz" und „+ Übung". Absenden → `POST /api/sessions` mit `exercises: [{exercise_id, sets: [{reps, weight_kg}]}]` und frischem `client_request_id`; `200` mit `X-Idempotent-Replay` wird still akzeptiert. Erfolg: `.success`-Haptik, Sheet zu, Refresh. Validierungs-`issues` landen als rote Feldhinweise (`danger`).

**Live-Training mit Pausentimer.** Der Session-Editor ist zugleich der Trainingsmodus im Studio. Jede Satzzeile hat rechts einen runden Button „Satz erledigt" (`checkmark.circle`, 44 pt Trefferfläche). Ein Tipp hakt den Satz ab (Zeile in `kraftSoft`, Haken in `kraft`, `.success`-Haptik) und startet die Pause. Unten erscheint dann die Pausenleiste auf `surface` mit einer Haarlinie oben: links der Countdown „2:00" in `display` Rounded mit gleich breiten Ziffern, daneben ein dünner Fortschrittsbalken in `kraft`, rechts „Überspringen". Der Timer speichert nur seinen Endzeitpunkt. Deshalb stimmt er auch bei gesperrtem Bildschirm und im Hintergrund. Bei 0:00 kommt eine lokale Mitteilung mit Ton, im Vordergrund zusätzlich `.warning`-Haptik, und die Leiste verschwindet. Der nächste erledigte Satz startet die Pause neu. Das Training liegt als Entwurf in einer JSON-Datei in Application Support (`FileDraftStore` in `WorkoutDraft.swift`) und wird nach jeder Änderung gespeichert, ein Absturz verliert also nichts. Erst „Training beenden" schickt die ganze Session als ein `POST /api/sessions` mit der `client_request_id`, die beim Start entstand. Schlägt das Netz fehl, bleibt der Entwurf liegen und wird erneut gesendet. Die Idempotenz des Backends verhindert doppelte Sessions. Einzelne Sätze gehen nicht live über `POST /api/session-exercises/:id/sets`, weil dieser Endpunkt keinen Idempotenzschlüssel hat und ein Retry einen Satz doppelt eintragen würde.

**Live Activity.** Läuft eine Pause, zeigt eine Live Activity den Countdown auf dem Sperrbildschirm und in der Dynamic Island. Sie nutzt `Text(timerInterval:countsDown:)` mit dem gespeicherten Endzeitpunkt. Das System zählt selbst herunter, die App schickt keine Updates und braucht keinen Push-Dienst. Sperrbildschirm: Übungsname in `sectionHead`, darunter `subhead` „Satz 2 von 3 erledigt", rechts der Countdown in `display` Rounded mit gleich breiten Ziffern, Akzent `kraft` auf `surface`. Dynamic Island kompakt: links `dumbbell.fill` in `kraft`, rechts der Countdown. Erweitert: zusätzlich „Überspringen", das über einen `LiveActivityIntent` die Pause beendet, ohne die App zu öffnen. Pro Training gibt es genau eine Activity. Der nächste erledigte Satz aktualisiert sie, statt eine neue zu starten. Bei 0:00 wechselt sie auf „Pause vorbei" (`staleDate` ist der Endzeitpunkt), „Training beenden" beendet sie. Technik: Widget-Extension `MakarraWidgets` mit ActivityKit, `NSSupportsLiveActivities` in der Info.plist der App, und die gemeinsamen `RestActivityAttributes` in einem Ordner, den beide Targets kompilieren.

### Native Funktionen

Die App nutzt, was iOS für ein Trainingslog mitbringt. Alles ist optional: Ohne Health-Freigabe oder Widget funktioniert die App genauso. Das Backend bleibt unverändert, weil `client_request_id` und das `409` beim doppelten Wiegedatum Dubletten schon abfangen.

| Funktion                                   | Was Henry davon hat                                                                                           | Technik                         |
| ------------------------------------------ | ------------------------------------------------------------------------------------------------------------- | ------------------------------- |
| Live Activity und Dynamic Island           | Pausen-Countdown auf Sperrbildschirm und Apple Watch, Überspringen ohne die App zu öffnen                     | ActivityKit in `MakarraWidgets` |
| Apple Health                               | Zwift-Fahrten kommen von selbst ins Log, Krafttrainings zählen in Health, das Gewicht der Waage landet im Log | HealthKit                       |
| Widgets                                    | Wochenring und Gewicht auf Home-Bildschirm, Sperrbildschirm und in StandBy                                    | WidgetKit, App Group            |
| Siri, Kurzbefehle, Spotlight, Aktionstaste | „Wiegen 78,4", „Neue Fahrt", „Training starten", Übungen in der Suche                                         | App Intents                     |
| Kontrollzentrum                            | „Training starten" mit einem Tipp                                                                             | `ControlWidget`                 |
| Wochen-Erinnerung                          | Sonntag 18 Uhr ein Hinweis, wenn das Kraftziel noch offen ist                                                 | lokale Mitteilung               |

**Apple Health.** Die App fragt erst im Zusammenhang um Freigabe: die Rad-Seite im Tracking-Tab nach Trainings, die Gewicht-Seite nach Körpergewicht. Fahrt-Import: Radtrainings anderer Quellen wie Zwift kommen über eine Anchored Query. Jede neue Fahrt wird ein `POST /api/sessions` mit `type: bike` und `client_request_id` gleich `hk-` plus Workout-UUID. Ein zweiter Import derselben Fahrt ist dadurch ein harmloses `200`. Der Anker rückt erst nach erfolgreichem Senden vor. Gewicht-Import: Körpergewicht anderer Quellen, pro Berliner Kalendertag der letzte Wert, als `POST /api/bodyweight`. Ein `409` heißt, der Tag ist schon da. Export: Nach erfolgreichem „Training beenden" schreibt die App ein Workout (Krafttraining, Start bis Ende), und jede Wiegung aus der App geht als Körpergewicht nach Health. Importe überspringen Proben, deren Quelle diese App ist. So entsteht keine Schleife.

**Widgets.** Widgets rufen nie die API auf und sehen nie den Token. Die App legt nach jedem Laden und Schreiben einen kleinen Schnappschuss in den App-Group-Container (Kraft diese Woche, Ziel, Fahrten, letztes Gewicht mit `delta_kg`, Zeitstempel) und lädt danach die Widget-Timelines neu. Familien: „Woche" klein, mittel und rund auf dem Sperrbildschirm, „Gewicht" klein und rechteckig auf dem Sperrbildschirm.

**App Intents.** `LogWeightIntent` (kg, optional Datum) sendet denselben Body wie das Wiegen-Sheet. `StartWorkoutIntent` öffnet das Live-Training. `AddEntryIntent` (Tracker) öffnet Fortschritt → Körper mit dem Formular des Trackers. `SkipRestIntent` beendet die Pause und ist derselbe Intent wie der Button in der Live Activity. Übungen sind ein `AppEntity` und in Spotlight auffindbar. Die Intents laufen im App-Prozess und lesen den Token aus dem Schlüsselbund. Ohne Token bitten sie, sich anzumelden.

**Apple Watch.** Seit ADR-014 gibt es die Watch-App `MakarraWatch`: Sie zeichnet das Krafttraining mit Puls auf und schickt Sätze per WatchConnectivity ans iPhone. Weitere Watch-Arbeit läuft in #69.

**Bewusst nicht in v1:**

- Push über APNs: bräuchte einen Push-Dienst im Backend und einen APNs-Schlüssel. Timer und Erinnerung laufen lokal.
- iCloud und CloudKit: Die Daten gehören dem Backend.
- Apple Intelligence für Freitext-Eingaben: Das kann der Coach-Bot schon über die API.
- Kamera, ARKit, Vision zur Formkontrolle, StoreKit, CarPlay: kein Nutzen für diese App.

## 4. Architektur-Skizze

**Ziel:** iOS 26 (nur Henrys Telefon, kein Backport), Swift 6, strict concurrency. Null Third-Party-Dependencies — URLSession, SwiftUI, Swift Charts, HealthKit, WidgetKit, ActivityKit reichen (analog zur Repo-Regel „keine neue Abhängigkeit ohne ADR").

```
ios/
  Makarra/
    App/          @main, LoginState (Auth-Zustand inkl. offline), MainTabs, Login
    Models/       Codable, 1:1 aus openapi.json
    Services/     APIClient (einziger HTTP-Layer), TokenStore, OfflineCache, HealthSync, WidgetSync, PhoneWatchLink
    Features/     Training/ Tracking/ Log/ Planning/ Programs/ Exercises/ Share/ Einstellungen/
    Intents/      App Intents
  MakarraWidgets/ Widgets, Live Activity, Kontrollzentrum
  MakarraWatch/   Watch-App (ADR-014)
  Shared/         von allen Targets kompiliert: Kennungen, Watch-Protokoll, String-Katalog
```

- **SwiftUI + Observation**: `@Observable AppModel` injiziert über `Environment`; pro Tab ein `@Observable` View-Model, das über `LoginState.send` lädt und das Ergebnis im Speicher hält. Keine `ObservableObject`, keine `@Published`.
- **APIClient**: eine Klasse, generisch: `func request<T: Decodable>(_ path: String, method:, query:, body:) async throws -> T`. Base-URL: Release `https://makarra.stammkneipe.dev`, Debug `http://127.0.0.1:8787` (ATS-Ausnahme nur im Debug-Build). Setzt den Bearer-Header aus `TokenStore`. Decodiert bei Nicht-2xx zuerst `ErrorBody` und wirft `APIError`.
- **Typen aus openapi.json**: `Exercise`, `SetEntry`, `SessionExercise`, `Bodyweight`, `Profile`, `ApiTokenInfo`, `AuthConfig` — Feldnamen identisch, snake_case → camelCase über `.convertFromSnakeCase`. Sessions als Diskriminierte Union, damit illegale Zustände unrepräsentierbar sind:

```swift
enum Session: Codable {
  case strength(StrengthSession)
  case bike(BikeSession)
  // decodiert über "type"; strength ohne exercises-Feld wird abgelehnt
}
```

Annahme: `PersonalBest`, `Progression`, `WeeksResponse`, `TrendResponse` sind im openapi-Entwurf noch leere Objekte; die App modelliert sie nach den Domain-Regeln in PLAN.md (`WeekStat` mit `strength_sessions`, `bike_sessions`, `met_target`; `Progression.kind` als Enum; Trend mit `delta_kg`, `window_delta_kg`, `slope_kg_per_week`) und pinnt sie gegen das in Phase 4 generierte `openapi.json`.

- **Fehlerfläche**: `APIError` spiegelbildlich zu `error.code`:

| `error.code`   | HTTP | App-Verhalten                                                                      |
| -------------- | ---- | ---------------------------------------------------------------------------------- |
| `unauthorized` | 401  | Keychain leeren, Root → Willkommen, Hinweis „Token ungültig oder widerrufen"       |
| `validation`   | 400  | `issues` → Feldfehler im Formular, sonst Alert mit `message`                       |
| `not_found`    | 404  | Leere Ansicht bzw. zurück zur Liste (fremde Ids sind 404, nicht 403 — kein Leaken) |
| `conflict`     | 409  | Alert mit `message` (Gewichtstag existiert, Replay, globale Übung)                 |
| `internal`     | 500  | Generischer Fehler, „Erneut"-Button                                                |

Netzwerkfehler (`URLError`) zeigen „Nicht geladen" mit „Keine Verbindung zum Server." und einem „Erneut"-Button.

- **Refresh**: v1 bei `scenePhase == .active` und per Pull-to-Refresh; `GET /api/health` als Online-Indikator für die Statuszeile. `BGAppRefreshTask` ist v2.
- **Offline**: Es gibt keinen Spiegel der Daten und kein SwiftData, aber einen Lesecache der zuletzt erfolgreichen Antworten (`OfflineCache`, #203). Ohne Netz gilt:
  - Der Start mit gespeichertem Token öffnet die App im Zustand `offline` statt der Anmeldung; jede gelungene Anfrage und jede Rückkehr in den Vordergrund prüft erneut.
  - Jede erfolgreiche `GET`-Antwort liegt auf dem Gerät (Application Support, pro Nutzer über den SHA-256 des Tokens getrennt, Data Protection des Sandbox, von Backups ausgenommen; der Token selbst bleibt nur im Schlüsselbund). Schlägt eine Anfrage ohne HTTP-Antwort fehl, zeigt die App die letzte Antwort mit einem Banner „Offline – letzter Stand: …" statt „Nicht geladen".
  - Gezeigt wird nur Gelesenes: Speichern, Löschen und alles andere Schreibende brauchen weiter Netz. `/api/export` und `/api/tokens` werden nicht gecacht.
  - Abmelden, Konto löschen und ein `401` löschen den Cache; ein Login mit einem anderen Token verwirft die Ordner anderer Konten.
  - Ein Body, der nicht mehr zum aktuellen Modell passt (ältere App-Version, kaputte Datei), wird verworfen statt gezeigt.
  - Das laufende Training funktioniert: Der Entwurf liegt als Datei auf dem Gerät, „Training beenden" schlägt ohne Netz fehl und lässt den Entwurf liegen; der nächste Versuch sendet dieselbe `client_request_id`, das Backend verhindert Dubletten. Entwürfe und Outbox bleiben vom Lesecache unberührt.
  - Wiegen, Fahrten und alle anderen Schreibvorgänge brauchen Netz, es gibt keine Warteschlange.
  - Widgets zeigen den letzten Schnappschuss aus der App Group.

- **Nicht in v1**: Push, Universal-Links-Handoff fürs Token, Offline-Schreib-Queue, Multi-Account-Wechsel im UI, iPad-Layout. Watch, Widgets, Live Activities und HealthKit-Import sind ausgeliefert (siehe Abschnitt 3).

### Kennungen

Gleiches Schema wie Ember (`dev.stammkneipe.ember`): ein Präfix pro App, alles darunter. Im Team `NFA76YYT27` gibt es so keine Kollisionen.

| Zweck                                                                       | Kennung                               |
| --------------------------------------------------------------------------- | ------------------------------------- |
| App                                                                         | `dev.stammkneipe.makarra`             |
| Widget-Extension `MakarraWidgets` (Widgets, Live Activity, Kontrollzentrum) | `dev.stammkneipe.makarra.widgets`     |
| App Group (Widget-Schnappschuss)                                            | `group.dev.stammkneipe.makarra`       |
| Schlüsselbund-Service für den API-Token                                     | `dev.stammkneipe.makarra.token`       |
| Hintergrund-Sync (`BGAppRefreshTask`)                                       | `dev.stammkneipe.makarra.refresh`     |
| Watch-App `MakarraWatch` (ADR-014)                                          | `dev.stammkneipe.makarra.watchkitapp` |

Der Token liegt nur im Schlüsselbund der App, ohne gemeinsame Zugriffsgruppe. Widgets lesen nur den Schnappschuss in der App Group.

## 5. Offene Fragen

Entschieden am 30.11.2026: Mindestversion iOS 26, die App schreibt in v1 selbst (Sessions und Wiegungen), Live-Training mit 2-Minuten-Pausentimer, die App liegt in `ios/` dieses Repos und nutzt die nativen Funktionen aus Abschnitt 3 (Live Activity, Apple Health, Widgets, App Intents, Kontrollzentrum, Wochen-Erinnerung).

1. `GET /api/tokens/current` ergänzen, damit die App „ihren" Token selbst widerrufen kann — ja?
2. Token-Übergabe per Universal Link statt Copy/Paste — v2 wert?
3. Rad braucht Minuten pro Woche — reicht lokale Aggregation, oder eigener Aggregate-Endpoint?
4. Debug-Build gegen `http://127.0.0.1:8787` nötig (ATS-Ausnahme nur Debug) — oder nur gegen Produktion?
5. Wochen-Erinnerung am Sonntag um 18 Uhr ok?
