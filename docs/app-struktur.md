# App-Struktur: Wo starte ich mein Training?

Stand 16.12.2026, `cf6474b`. Grundlage sind die Einstiegspunkte im Code und die
Zustände ohne Plan, mit Tagesplan und mit laufendem Programm.
Die Pfade beginnen bei `ios/Makarra/` und
`android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/`.

**Vier Tabs behalten.** Beide Apps öffnen **Kraft**. **Heute** ist dort ein Abschnitt.
Ein eigener Tab würde dieselbe Startentscheidung zweimal anbieten.
**Fortschritt** gehört als Unterseite zu Kraft. Für die Trainerverwaltung reicht ein Link im Konto.
Siehe `App/MainTabs.swift:5` und `MakarraNav.kt:51`.

## Hoch: Start vor Auswertung

![Kraft mit Tagesplan. Links iOS vorher und nachher, rechts Android vorher und nachher.](app-struktur.webp)

Links zeigt der iPhone-Simulator denselben Tagesplan vor und nach der Änderung.
Rechts zeigt Robolectric den Android-Tab mit Testdaten. In beiden Beispielen
ist der Start jetzt ohne Scrollen sichtbar.

1. **Der Tagesplan verschwand unter der Statistik.** Nur ohne Plan und ohne aktives
   Programm stand **Heute** oben. Sonst kamen erst Wochen, Kalender, Meilensteine,
   Monatsrückblick, Muskelvolumen und die Liste der Übungen. iOS zeigt zunächst
   höchstens sechs Übungen, Android alle. Jetzt kommt der Start vor der Statistik.
   Auf iOS folgen die Wochenübersicht und die Planung vor Kalender und Progression.
   Ein aktives Programm mit nächster Einheit hat Vorrang, wenn heute kein Plan offen ist.
   Auf Android öffnet die Programmzeile nur die Liste. Dort steht **Heute** immer zuerst.
   Siehe `Features/Training/KraftView.swift:175`, `Features/Programs/ProgramSection.swift:73`
   und `training/KraftOverview.kt:78,253` sowie `Features/Training/KraftStatsProgress.swift:29`.
2. **Der Android-Rechner hatte keinen Einstieg.** `training/KraftOverview.kt:92` verwendet
   `stats/StatsSections.kt:27`. Dort fehlte der Rechner. Nur `stats/KraftStatsScreen.kt:103`
   zeigte ihn. `stats/StatsRoute.kt:26` registriert diese Übersicht, aber keine Schaltfläche
   öffnet sie. Demo und Test rufen sie direkt auf. Jetzt verwenden beide Ansichten denselben
   Rechner unter der Progression. Er funktioniert auch ohne Trainingshistorie.
   Siehe `Features/Training/CalculatorViews.swift:10` und ADR-035.

## Mittel: Aufgaben innerhalb von Kraft trennen

- [**Fortschritt**](https://github.com/stammkneipe-dev/makarra/issues/368). Das Wochenziel bleibt auf Kraft. Darunter führt ein Eintrag zu
  **Fortschritt**. Dort stehen **Leistung** mit Muskelvolumen, Progression und Rechner
  sowie **Rückblick** mit Wochenvergleich, Kalender, Meilensteinen und Monat teilen.
  Den Rechner unabhängig von der Länge der Übungsliste erreichbar machen.
  Auf Android nur eine Detailansicht pflegen. Die Trainingsliste im Verlauf beantwortet
  dagegen die Frage, was an einem bestimmten Tag passiert ist.
  Siehe `Features/Training/KraftStatsViews.swift:10` und `stats/HeatmapSections.kt:61`.
- [**Start und Planung**](https://github.com/stammkneipe-dev/makarra/issues/366). Auf iOS steckt **Nach Muskelgruppen** hinter dem Symbol oben rechts.
  Auf Android stehen der Baukasten und **Pläne und Vorlagen** im Leerzustand jetzt
  nur einmal. Bei einem Tagesplan stehen die Alternativen erst unter **Demnächst**.
  Die Startarten frei, nach Muskelgruppen oder nach Plan einmal bei **Heute** anbieten.
  Termine, Vorlagen, Routinen und mehrwöchige Programme unter **Planen** bündeln.
  Den laufenden Plan direkt starten lassen. Satzarten, RPE, RIR und Entlastungswochen
  bleiben am Satz oder Programm.
  Siehe `Features/Training/KraftView.swift:64,195`, `Features/Planning/RoutineViews.swift:19`
  und `training/KraftOverview.kt:149,196`.
- [**Abgeschlossene Pläne**](https://github.com/stammkneipe-dev/makarra/issues/365). iOS übernimmt alle Status für heute. Ein erledigter Plan
  verdrängt die Startaktionen, obwohl seine Karte keinen Start mehr hat. Android
  berücksichtigt nur offene Pläne. Auf beiden Plattformen nach offenen Plänen entscheiden.
  Erledigte Einheiten bleiben im Verlauf.
  Siehe `Features/Training/TrainingModel.swift:145`, `Features/Training/KraftView.swift:283`
  und `training/KraftOverview.kt:142`.
- [**Gym wechseln**](https://github.com/stammkneipe-dev/makarra/issues/363). Die Auswahl sortiert nach Ausstattung, nennt aber das aktive Gym
  nicht. Im Übungspicker und beim Tausch den Namen und einen Wechsel anbieten.
  Die Geräte weiterhin in den Einstellungen verwalten. Die Hantelscheiben gelten für
  das Profil, nicht pro Gym. Siehe `Features/Training/ExercisePicker.swift:102`,
  `Features/Training/SwapExerciseSheet.swift:78`, `exercises/ExercisePicker.kt:47`
  und `training/SwapExerciseDialog.kt:90`.

## Mittel: Konto und Web verbinden

[**Trainer und Freigaben**](https://github.com/stammkneipe-dev/makarra/issues/367) im Konto verlinken, **Training importieren** bei den Daten neben
dem Export. Beide Links als Browserwechsel kennzeichnen. Heute führt der Weg auf Android
über die Token-Erstellung zum Dashboard. Auf iOS zeigt der Tagesplan bereits den Autor.
Der Trainer braucht keinen eigenen Tab. Siehe `settings/SettingsRoute.kt:137`,
`Features/Einstellungen/SettingsView.swift:310` und `Features/Training/KraftView.swift:247`.

`src/routes/connections.ts:41` liefert weiterhin `/dashboard` für Konto, Zugriffe und
Tokens aus. `src/dashboard/dashboard.ts:70` verlinkt den Import unter **Training begleiten**.
Den Import dort zu den eigenen Daten verschieben. `/export` ist ein Browserdownload mit
Sitzung, die Apps teilen den Export aus `/api/export`. Die Ablösung läuft unter
[#119](https://github.com/stammkneipe-dev/makarra/issues/119).
Siehe `src/routes/export-page.ts:16` und `src/routes/account.ts:25`.

## Niedrig: Einstellungen ordnen

Das Profil bleibt oben. Unter **Training** Pausen, Aufwärmen, Übungen und Erinnerungen sammeln.
**Ausstattung** mit aktivem Gym vor dem langen Scheibenformular zeigen. Apple Health
und Health Connect gehören zu **Verbindungen**. Auf iOS fordert Tracking den Zugriff
im passenden Moment an, die Einstellungen zeigen den Status. Das sind zwei Aufgaben.
[API-Token vor die Kontolöschung setzen](https://github.com/stammkneipe-dev/makarra/issues/364).
Heute folgt auf iOS der Coach-Bot erst danach.
Siehe `Features/Einstellungen/SettingsView.swift:91,340`, `Features/Log/HealthViews.swift:84`
und `settings/SettingsScreen.kt:106`.

## Tracking und Verlauf behalten

Beide Apps trennen Gewicht, Maße, Rad und Schwimmen innerhalb von **Tracking**.
Dort erfassen Nutzer Werte und prüfen Trends oder die Sportwoche. **Verlauf** filtert
Trainingseinheiten sportübergreifend und öffnet Details. Rad und Schwimmen tauchen
bewusst in beiden Ansichten auf. Gewicht und Maße brauchen keinen zweiten Verlauf.
Siehe `Features/Tracking/TrackingView.swift:38`, `Features/Log/VerlaufView.swift:19`,
`tracking/TrackingRoutes.kt:191,325` und `tracking/HistoryScreen.kt:79`.
