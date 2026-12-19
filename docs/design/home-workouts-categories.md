# Training zuhause, fertige Einheiten und Kategorien

Status: Entwurf, 2026-12-19. ADR: [ADR-037](../decisions/ADR-037-home-workouts-categories.md). Phase 1 und 2 baut der Worker-PR `feat/home-workouts-categories`; iOS und Android folgen in eigenen PRs. Phase 3 (Körperstellen schonen) ist ein eigener PR danach.

## Ziel

1. Pläne ohne Studio: Programme nur mit Körpergewicht. Das Onboarding kann „Zuhause ohne Geräte“ vorschlagen.
2. Einzelne fertige Einheiten zum direkten Starten, meist 10–15 Minuten („Zuhause Ganzkörper 15 min“).
3. Programme und Einheiten in Kategorien, damit die Apps Abschnitte zeigen.
4. Filter nach vorhandenem Equipment („ohne Hanteln“) und nach Dauer.
5. Später: Körperstellen schonen, neutral pro Übung beschrieben (Phase 3).

## Ist-Zustand (geprüft)

- `programs.equipment` hat `CHECK IN ('gym', 'dumbbells')` (`migrations/0011_programs.sql`). 16 eingebaute Programme: 13 `gym`, 3 `dumbbells`.
- Katalog nach `equipment`: barbell 170, dumbbell 123, other 95, bodyweight 88, cable 81, machine 58, kettlebell 56, null 55, band 20.
- Die Kurzhantel-Programme nutzen `goblet-squat`, das im Katalog `kettlebell` ist. Ein abgeleiteter Bedarf zeigt das ehrlich: `dumbbell, kettlebell`.
- iOS dekodiert `ProgramList.programs` über `KnownElements<Program>` mit Tag `equipment` (`ios/Makarra/Models/Programs.swift`). Android nutzt `KnownElementsSerializer` für `programs` (`android/core/network/.../Envelopes.kt`), der jedes Element mit `SerializationException` überspringt; `MakarraJson` hat `ignoreUnknownKeys = true`.
- Es gibt keine eingebauten Dehnübungen im Katalog. `90-90-hamstring`, `all-fours-quad-stretch`, `knee-circles` usw. stehen in `0029_catalog_equipment.sql`, existieren aber nicht als Zeilen (UPDATE ohne Treffer). Eine Mobility-Einheit braucht zuerst Katalogzeilen.
- Die Apps starten heute ein Training über einen Plan (`POST /api/plans`, auch einmalig, PR #410). iOS-Starter (`ios/Makarra/Features/Planning/Starters.swift`) sind app-lokal.
- Gym-Profile (`gyms.equipment`, #291) speichern pro Ort das vorhandene Equipment im Katalog-Vokabular. `equipmentAvailable` in `src/domain/gyms.ts` kennt die Regel „bodyweight und unbekannt brauchen nichts“.

## Entscheidungen

### Kategorien

- **Kleine geschlossene Menge, stabile IDs, eine Liste pro Element.** `categories: string[]`, der erste Eintrag ist der Abschnitt, in dem das Element steht; weitere sind Filter-Tags.
- **v1-IDs:** Ort `gym`, `dumbbells`, `home`; Fokus `full_body`, `upper_body`, `lower_body`, `core`, `mobility` (reserviert, noch kein Inhalt).
- **Programme und Einheiten teilen dieselbe Menge.** Ein Abschnitt „Zuhause“ kann so Programme und Einheiten zeigen.
- **Programme leiten ihre Kategorie ab:** `[equipment]`. Kein neuer Speicher, keine Drift. Einheiten speichern ihre Liste in `ready_workouts.categories` (JSON), weil der Fokus nicht ableitbar ist.
- **Labels und Reihenfolge besitzen die Apps.** Die Apps haben ohnehin Strings in de/en/es/pt; der Server kennt für Programme nur en/es-Übersetzungen. Die Reihenfolge der Abschnitte ist die feste Reihenfolge der Menge oben. Eine unbekannte ID ignoriert die App (kein Abschnitt). Eine neue Kategorie braucht so nur ein App-Update, wenn sie sichtbar sein soll.
- „Einsteiger“ und „kurz“ sind keine Kategorien: `experience` und `estimated_minutes` decken sie als Filter ab.

Abgelehnt: Server-eigene Labels (`display_name` pro Kategorie) – mehr Übersetzungstabellen für sechs Wörter; mehrere gleichrangige Kategorien ohne Primärabschnitt – die App müsste raten, wo ein Element steht.

### Equipment-Bedarf und Filter „ohne Hanteln“

- **Neu `requires: ExerciseEquipment[]`** auf Programmen und Einheiten, abgeleitet aus den Übungen: Vereinigung von `exercises.equipment`, ohne `bodyweight`, in kanonischer Reihenfolge (`src/domain/gyms.ts`). Ein reines Körpergewichtsprogramm hat `[]`.
- Filter ist eine Teilmengenprüfung: ein Element passt, wenn `requires ⊆ vorhandenes Equipment`. „Nur Körpergewicht“ heißt `requires = []`; „ohne Hanteln“ heißt kein `barbell`/`dumbbell`.
- Übungen mit `equipment = null` (55) zählen als `other`, damit der Filter nichts als „ohne Geräte“ ausgibt, was es nicht sicher ist. Das weicht bewusst von `equipmentAvailable` ab (dort sortiert `null` nur nach hinten). Der eingebaute Zuhause-Inhalt nutzt keine `null`-Übung.
- `programs.equipment` bleibt und bekommt `home`. Es ist das grobe Etikett für alte Apps und die Kategorie; `requires` ist die genaue Information. Kein Ersatz, eine Ergänzung.
- **Serverfilter optional:** `GET /api/programs?available=band,kettlebell` und `GET /api/ready-workouts?available=…` liefern nur passende Elemente. `bodyweight` ist immer vorhanden. Ohne Parameter bleibt die Liste wie heute (plus neue Elemente).
- Die Quelle für „vorhanden“ ist in den Apps die Onboarding-Antwort oder das aktive Gym-Profil.

### Dauer

- **Neu `estimated_minutes`** pro Einheit und pro Programm-Training, abgeleitet: je Satz Arbeit (`duration_s` oder 3 s pro Wiederholung) plus Pause, plus 30 s Wechsel pro Übung, auf 5 Minuten gerundet, mindestens 5. Reine Funktion `estimatedMinutes` in `src/domain/workout-duration.ts`.
- Abgeleitet statt gespeichert, weil ein gespeicherter Wert beim nächsten Inhaltsedit veraltet und eigene Programme sonst keinen hätten. Die Formel ist grob; Ziel ist „10 / 15 / 30 Minuten“, keine Stoppuhr.

### Zuhause-Stufen und Onboarding

- **Stufe 1 (dieser PR): nur Körpergewicht.** Inhalt mit `requires = []`.
- **Stufe 2: Körpergewicht plus Band oder Kettlebell (dieser PR).** Eigene Programme und Einheiten mit `requires = ["band"]` bzw. `["kettlebell"]`; sie erscheinen nur, wenn das Equipment vorhanden ist. Die Kurzhantel-Programme passen ebenfalls über `requires`.
- **Equipment in den Apps:** im Onboarding gefragt und in den Einstellungen änderbar (Henry). Die Apps schicken es als `?available=`; der Server speichert nichts dazu.
- Onboarding-Label „Zuhause ohne Geräte“ ist freigegeben.
- **Onboarding:** Die bestehende Frage „Welche Geräte?“ bekommt eine dritte Antwort „Zuhause ohne Geräte“, keine neue Seite. `ProgramSuggestion` wählt dann `zuhause-ganzkoerper-1/2/3` nach Häufigkeit. Fehlt die ID (älterer Server), greift der bestehende Fallback auf das erste eingebaute Programm.

### Fertige Einheiten

- **Eigene Tabellen** `ready_workouts`, `ready_workout_exercises`, `ready_workout_translations` (nur Built-ins, Slug-IDs). Gleichförmige Sätze wie `program_exercises`: `sets`, `reps`, `rest_seconds`, `duration_s`.
- Abgelehnt: `templates` mit `user_id NULL` – Tabellen-Neubau, und jede Template-Abfrage, Routine-Cron und Export müsste Built-ins ausschließen. Abgelehnt: Programm mit einer Einheit – Wochen, Deload und Läufe ergeben für eine einmalige Einheit keinen Sinn.
- **API:** `GET /api/ready-workouts` (`{ready_workouts: ReadyWorkout[]}`), `GET /api/ready-workouts/:id`, `POST /api/ready-workouts/:id/plan` mit `{planned_on, client_request_id?}` legt einen normalen Plan an (201, Replay 200).
- **Starten in den Apps:** über den vorhandenen Plan-Weg. Entweder `POST /api/ready-workouts/:id/plan` mit heute, dann wie ein geplanter Plan starten; oder lokal in `PlanDraft`/Plan-Body übersetzen und `POST /api/plans` schicken (geht auch gegen ältere Server). Der Plan ist danach ein gewöhnlicher Plan; nichts Neues im Tracking.
- **MCP:** `list_ready_workouts` (nur lesen). Ein Agent startet über `create_plan`.

### Kompatibilität alter Apps (AGENTS.md Regel 6)

- Alle neuen Felder sind zusätzlich und im OpenAPI nicht `required`. Keine Umbenennung.
- **`equipment = 'home'`:** Ein altes iOS überspringt das Programm still (`KnownElements`, Tag `equipment`). Ein altes Android überspringt es ebenso (`KnownElementsSerializer`). Alte Apps sehen also genau die 16 Programme von heute. `GET /api/programs/:id` eines Zuhause-Programms würde ein altes iOS nicht dekodieren; alte Apps kennen die ID aber nicht.
- Ein auf einem neuen Gerät gestarteter Zuhause-Lauf erscheint in alten Apps als Lauf (Läufe tragen kein `equipment`); das Programm fehlt nur in der Liste.
- Ein Test belegt: die Liste enthält `home`-Programme nur mit dem neuen Wert, und alle bisherigen Felder sind unverändert.

### Migration

`0042_home_workouts.sql`: `programs` wird nach dem Muster von 0020 neu gebaut (IDs beiseite, `defer_foreign_keys`, Drop, Neuanlage, Kopie), um `home` in den CHECK aufzunehmen. Danach Seed der drei Programme, fünf Einheiten und Übersetzungen (en, es). Idempotent per `ON CONFLICT`. Test: `PRAGMA foreign_key_check` leer, alle Läufe, Grants und Übersetzungen erhalten.

## Inhalt

Alle IDs sind im lokalen Katalog nach `migrations/0001–0041` geprüft, `equipment = 'bodyweight'`, Name auf Deutsch vorhanden:

| ID                            | Name                                 | Maß  |
| ----------------------------- | ------------------------------------ | ---- |
| `bodyweight-squat`            | Kniebeuge mit Körpergewicht          | reps |
| `incline-push-up`             | Liegestütz auf erhöhter Fläche       | reps |
| `pushups`                     | Liegestütz                           | reps |
| `push-ups-with-feet-elevated` | Liegestütz mit erhöhten Füßen        | reps |
| `push-up-to-side-plank`       | Liegestütz mit Seitstütz             | reps |
| `bench-dips`                  | Bankdips (Stuhl oder Sofakante)      | reps |
| `butt-lift-bridge`            | Butt Lift (Brücke)                   | reps |
| `single-leg-glute-bridge`     | Einbeinige Glute Bridge              | reps |
| `glute-kickback`              | Glute Kickback                       | reps |
| `step-up-with-knee-raise`     | Step-up mit Knieheben (Treppenstufe) | reps |
| `leg-lift`                    | Beinheben im Stand                   | reps |
| `dead-bug`                    | Dead Bug                             | reps |
| `reverse-crunch`              | Reverse Crunch                       | reps |
| `russian-twist`               | Russian Twist                        | reps |
| `plank`                       | Unterarmstütz                        | time |
| `side-bridge`                 | Seitstütz                            | time |

### Programme (8 Wochen, kein Deload)

Progression wie bei den Körpergewichtsübungen der Kurzhantel-Programme: `double` mit `increment_kg: 0` (Wiederholungen steigen bis `rep_max`, dann bleibt es), Halteübungen `none`. Die Steigerung zwischen den Programmen kommt über schwerere Varianten (`next_program_id` 1× → 2× → 3× → Kurzhantel 3×).

- **Zuhause Ganzkörper 1×** (`zuhause-ganzkoerper-1`, Einsteiger): Kniebeuge 3×12 (12–20), Liegestütz erhöht 3×8 (8–15), Brücke 3×12 (12–20), Glute Kickback 2×10 (10–15), Dead Bug 2×8 (8–12), Unterarmstütz 3×30 s. Etwa 30 min.
- **Zuhause Ganzkörper 2×** (`zuhause-ganzkoerper-2`, Einsteiger): A wie oben ohne Kickback; B: Step-up 3×8 (8–12), Liegestütz 3×6 (6–12), einbeinige Brücke 3×8 (8–12), Reverse Crunch 3×10 (10–15), Seitstütz 2×20 s.
- **Zuhause Ganzkörper 3×** (`zuhause-ganzkoerper-3`, Fortgeschritten): A: Kniebeuge 4×15 (15–25), Liegestütz 4×8 (8–15), einbeinige Brücke 3×10 (10–15), Bankdips 3×8 (8–15), Unterarmstütz 3×45 s; B: Step-up 3×10 (10–15), Liegestütz mit erhöhten Füßen 3×6 (6–12), Brücke 3×15 (15–25), Glute Kickback 3×12 (12–20), Reverse Crunch 3×12 (12–20), Seitstütz 3×30 s.

### Einheiten

| ID                       | Titel                     | Kategorien       | Inhalt                                                                                                                   | ca. |
| ------------------------ | ------------------------- | ---------------- | ------------------------------------------------------------------------------------------------------------------------ | --- |
| `zuhause-ganzkoerper-15` | Zuhause Ganzkörper 15 min | home, full_body  | Kniebeuge 3×12, Liegestütz erhöht 3×10, Brücke 3×12, Dead Bug 2×8, Unterarmstütz 2×30 s                                  | 15  |
| `zuhause-beine-po-15`    | Beine & Po 15 min         | home, lower_body | Kniebeuge 3×15, einbeinige Brücke 3×10, Glute Kickback 3×12, Brücke 2×15, Beinheben 2×12                                 | 15  |
| `zuhause-oberkoerper-15` | Oberkörper 15 min         | home, upper_body | Liegestütz erhöht 3×10, Liegestütz 3×8, Bankdips 3×10, Liegestütz mit Seitstütz 2×6, Seitstütz 2×20 s                    | 15  |
| `zuhause-core-10`        | Core 10 min               | home, core       | Dead Bug 2×10, Reverse Crunch 2×12, Unterarmstütz 2×30 s, Seitstütz 2×20 s, Russian Twist 2×16                           | 10  |
| `zuhause-ganzkoerper-30` | Zuhause Ganzkörper 30 min | home, full_body  | Kniebeuge 3×15, Liegestütz 3×10, einbeinige Brücke 3×10, Bankdips 3×10, Brücke 3×15, Dead Bug 2×10, Unterarmstütz 3×30 s | 30  |

Stufe 2:

| ID                         | Titel                        | requires   | Inhalt                                                                                                                                                                                   |
| -------------------------- | ---------------------------- | ---------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `zuhause-band-2`           | Zuhause mit Band 2×          | band       | A: Kniebeuge mit Band, Liegestütz erhöht, Aufrechtes Rudern mit Band, Brücke, Unterarmstütz; B: Good Morning mit Band, Schulterdrücken mit Band, Band Pull-Apart, Monster Walk, Dead Bug |
| `zuhause-band-3`           | Zuhause mit Band 3×          | band       | mehr Sätze, Liegestütz, einbeinige Brücke, Seitheben und Wadenheben mit Band, Step-up                                                                                                    |
| `kettlebell-ganzkoerper-2` | Kettlebell Ganzkörper 2×     | kettlebell | A: Goblet Squat, einarmiges Bodenpressen, einarmiges Rudern, Brücke, Unterarmstütz; B: einarmiger Swing, einarmiges Schulterdrücken, einbeiniges Kreuzheben, Liegestütz, Dead Bug        |
| `zuhause-band-15`          | Band Ganzkörper 15 min       | band       | Kniebeuge, Schulterdrücken, Aufrechtes Rudern, Pull-Apart, Good Morning (alle mit Band)                                                                                                  |
| `zuhause-kettlebell-15`    | Kettlebell Ganzkörper 15 min | kettlebell | Goblet Squat, Swing, Rudern, Bodenpressen, Unterarmstütz                                                                                                                                 |

Band-Übungen steigern nur Wiederholungen (`increment_kg: 0`); am Ende nimmt man ein stärkeres Band. Kettlebell-Übungen steigern erst Wiederholungen, dann 4 kg (übliche Kettlebell-Stufe). Alle Band-Übungen stellen das Band unter die Füße; Übungen mit Anker an Pfosten oder Bank sind ausgelassen.

**Mobility 10 min** braucht Dehnübungen. Der Katalog-Import (PR #429, Migration 0043) bringt alle 137 übersprungenen free-exercise-db-Zeilen (123 Dehnungen, 14 Ausdauer). Die Einheit `zuhause-mobility-10` kommt nach dessen Merge in einer eigenen Migration auf diesem Branch, damit #427 nicht von #429 abhängt.

## Phase 3: Körperstellen schonen (eigener PR, nicht in diesem)

Nicht diagnosebasiert. Nutzer wählen Körperstellen, die sie schonen wollen, keine Erkrankung.

- **Regionen (geschlossen, stabile IDs):** `knee`, `hip`, `lower_back`, `shoulder`, `wrist`, `neck`, `ankle`, `elbow`.
- **Pro Katalogübung:** `joint_load: {region: "low" | "medium" | "high"}`; fehlend heißt „nicht bewertet“, bis das Review fertig ist, danach `low`. Dazu `movement_flags: ("jumping" | "deep_knee_flexion" | "kneeling" | "overhead" | "spinal_flexion_loaded" | "wrist_extension_loaded")[]`. Speicher: Tabelle `exercise_joint_load(exercise_id, region, level)` und Spalte `exercises.movement_flags` (JSON), beide nur für Katalogzeilen, `reviewed_at` pro Übung. Die API gibt nur geprüfte Werte aus.
- **Filter (Client):** gewählte Regionen; Übungen mit `high` auf einer gewählten Region werden ausgeblendet oder markiert, `medium` mit Hinweis. Programme und Einheiten zeigen „schont: Knie, Rücken“, abgeleitet: keine ihrer Übungen hat `high` auf der Region. Tausch-Vorschlag über `GET /api/exercises/:id/similar`, nach geringerer Last sortiert.
- **Sprache:** über die Übung, nie über die Gesundheit: „belastet das Knie stark“, „knieschonend“. Keine Krankheitsnamen in UI oder Daten.
- **Fester Hinweis überall, wo es erscheint (Henry, 2026-12-19):** „Diese Angaben beschreiben die Übung, nicht deinen Körper. Wenn dir etwas wehtut oder du eine Verletzung hast, frag lieber in der Physiotherapie oder ärztlich nach.“
- **MDR:** Die Angaben beschreiben Übungen allgemein und für alle gleich; keine patientenspezifische Empfehlung. So bleibt die App außerhalb der Medizinprodukte-Zweckbestimmung. Das ist eine Einschätzung, keine Rechtsprüfung.
- **Datenschutz (DSGVO Art. 9):** Die Auswahl kann auf Gesundheit schließen lassen. Standard: nur auf dem Gerät (UserDefaults / DataStore), Filter im Client. Der Server liefert nur Übungs-Metadaten und erfährt die Auswahl nie. Server-Sync (mehrere Geräte, MCP) ist eine offene Frage: braucht ausdrückliche Einwilligung, Eintrag in der Datenschutzerklärung, Export und Löschung.
- **Onboarding:** optionale Unterfrage „Möchtest du bestimmte Körperstellen schonen?“ auf der Geräte-Seite, Standard keine, überspringbar. Keine neue Seite.
- **Wer bewertet:** ein konservativer Regelvorschlag aus Katalog-IDs (Muster wie `jump`, `lunge`, `squat`, `kneel`, `overhead`, `deadlift`) ist in [home-workouts-joint-load-review.md](home-workouts-joint-load-review.md) gelistet. Kein Wert wird ohne menschliches Review sichtbar; am besten prüft eine Physiotherapeutin die Liste.

## PRs

1. **Worker (dieser):** Migration 0042, `requires`, `categories`, `estimated_minutes`, `equipment = home`, `?available=`, Ready-Workout-Routen, MCP `list_ready_workouts`, OpenAPI, Tests.
2. **iOS:** `ProgramEquipment.home`, Geräte-Antwort „Zuhause ohne Geräte“ in `ProgramAnswers`/`ProgramSuggestion`, Abschnitte in der Programmliste, Liste „Fertige Einheiten“ als Plan-Quelle neben „Vorschläge“, Filter nach Equipment und Dauer, Strings de/en/es/pt.
3. **Android:** dasselbe in `ui/onboarding`, `ui/programs`, `ui/planning`; `ProgramEquipment.Home`, Modelle in `core/model`.
4. **Phase 3:** Worker-Metadaten nach Review, dann Apps.

## Offene Fragen an Henry

- Gelenklast-Review (Phase 3): wer prüft die Liste?
- Regionen-Auswahl je auf dem Server speichern (Sync, MCP)? Dann Einwilligung und Datenschutzerklärung.
- Deutsche Schritte für die 137 neuen Katalogzeilen: über die bestehende Übersetzungs-Pipeline nachziehen?
