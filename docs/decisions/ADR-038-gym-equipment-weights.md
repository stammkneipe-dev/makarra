# ADR-038 Detaillierte Studio-Ausstattung, verfügbare Gewichte und Übungsregeln

## Kontext

Studios (#291, `migrations/0033_gyms.sql`) kennen nur die acht groben Werte von `ExerciseEquipment`. Damit lässt sich nicht sagen, ob eine Übung im Studio geht: Bankdrücken braucht Langhantel und Bank, Latziehen braucht den Latzug, nicht irgendein Kabel. Vorbild ist das Gym-Setup von Alpha Progression. Henry will vier Punkte: eine feine Ausstattungsliste, eine Zuordnung jeder Katalogübung zu ihrer Ausstattung, verfügbare Gewichte je Gerät und Erlauben/Ausblenden je Übung. Ein Plangenerator gehört nicht dazu.

Alte Apps laufen weiter (AGENTS.md, Architektur 6): `Gym.equipment` bleibt lesbar und schreibbar.

## Entscheidung

**Eine feine Liste mit 36 stabilen Ids** in `src/domain/equipment.ts`, in sechs Gruppen (Freie Gewichte, Bänke & Racks, Eigengewicht, Kabel, Maschinen, Sonstiges). Ids werden nie umbenannt, nur angehängt. Die Apps besitzen die Texte in de/en/es/pt/uk/ar und überspringen unbekannte Ids.

**Additive Felder am Studio.** `equipment_detail`, `weights`, `exercise_allow` und `exercise_deny` kommen als JSON-Spalten dazu (Migration 0044). `equipment` bleibt und wird aus `equipment_detail` abgeleitet (jede Id hat höchstens einen groben Wert; Bänke und Racks haben keinen). Schreibt eine alte App nur `equipment`, ändert `applyCoarsePatch` die feine Liste: weggefallene grobe Werte nehmen ihre Ids mit, neue bringen ihre ganze Erweiterung, Bänke und Racks bleiben. Die Migration erweitert bestehende Studios mit `expandCoarse` (z. B. `machine` → alle Maschinen, `barbell` → Langhantel, SZ-Stange, Bänke, Bankdrück- und Kniebeugenrack).

**Bedarf je Übung als UND aus ODER-Gruppen.** `[["barbell"], ["bench_press_rack", "flat_bench", "adjustable_bench"]]` heißt: Langhantel und eine dieser Bänke. Regeln lesen den englischen Namen und das grobe `equipment` der Zeile (`src/domain/exercise-needs-rules.ts`), eine geprüfte Override-Tabelle (`exercise-needs-overrides.ts`) gewinnt. Der Bedarf wird zur Laufzeit berechnet, nicht in D1 gespeichert: ein Besitzer, keine Migration bei jeder Regeländerung, und die Review-Datei `docs/design/exercise-equipment-review.md` kommt aus demselben Code (`scripts/exercise-needs-review.mjs`). Eigene Übungen brauchen eine beliebige Id ihres groben Werts. Eine Katalogübung ohne Zuordnung (`other` ohne Regel, Strongman, Plyometrie, Dehnungen ohne Gerät) gilt als „nicht beurteilbar“ und wird nie ausgeblendet.

**Filter.** `GET /api/exercises?gym=active`, `search_exercises` mit `gym: active` und `GET /api/ready-workouts?gym=active` filtern nach dem aktiven Studio. Ohne Parameter bleibt alles wie bisher, damit alte Apps nichts verlieren. Ausblenden schlägt alles, Erlauben zeigt eine Übung ohne Ausstattung, eigene Übungen bleiben immer sichtbar (außer ausgeblendet). Tauschvorschläge und Sitzungsvorschläge folgen dem aktiven Studio immer: Ausgeblendete fallen weg, im Vorschlag werden nicht machbare Übungen nicht angeboten, beim Tausch rutschen sie nach hinten (`equipment_available: false`), wie seit #291.

**Kompatibilität mit ADR-037.** `requires` bei Programmen und Workouts bleibt grob. `?available=` versteht weiter nur grobe Werte; `?gym=active` ist der feine Pfad. Jede feine Id hat einen groben Wert oder keinen, deshalb lässt sich jede grobe Liste aus einer feinen ableiten.

**Gewichte.** `weights` ist eine Liste `{equipment, exercise_id, ranges[{min_kg, max_kg, step_kg}]}`. Ein Eintrag mit `exercise_id` gewinnt über den des Geräts. Sonst gilt der erste Eintrag zu einer Id aus dem Bedarf der Übung. Langhanteln haben keine Bereiche, dort bleibt der Scheibenrechner (ADR-029) unverändert.

**Progressionsregel.** Ohne Gewichtsliste bleibt alles beim Alten: 12 Wiederholungen in jedem Satz, dann +2,5 kg. Mit Liste:

1. Ziel ist die schwerste verfügbare Last über der aktuellen, höchstens 2,5 kg darüber. Erreicht wird sie wie bisher mit 12 Wiederholungen.
2. Gibt es keine solche Last, ist das Ziel die nächste verfügbare Last. Ist der Sprung groß (mehr als 2,5 kg und mehr als 10 % der aktuellen Last), müssen erst alle Sätze 15 Wiederholungen schaffen. Sonst reichen 12.
3. Gibt es keine schwerere Last, gibt es weiter `add_reps`.

Die Regel ist in `src/domain/progression.ts` umgesetzt und in `test/domain-gym-equipment.spec.ts` getestet. Die Antwortform `Progression` bleibt gleich.

## Abgelehnt

- **Bedarf als Spalte in `exercises`:** Bei jeder Regeländerung bräuchte es eine Migration, und Regeln und Daten könnten auseinanderlaufen.
- **Grobe Werte erweitern** (`ExerciseEquipment` um 30 Werte): Alte Apps müssten neue Enum-Werte kennen, und Bänke sind keine Ausstattung einer Übung, sondern deren Unterlage.
- **Standardmäßig filtern:** Alte Apps sähen plötzlich weniger Übungen, ohne den Grund anzeigen zu können.
- **Gewichte in einer eigenen Tabelle:** Die Liste ist klein, wird immer ganz geschrieben und gehört genau einem Studio.

## Folgen

- iOS und Android bekommen die Oberfläche in Folge-PRs (`docs/design/gym-equipment.md`).
- Neue Katalogübungen ohne passende Regel erscheinen in der Review-Datei unter „Unmapped“ und bleiben überall sichtbar, bis eine Regel oder ein Override sie zuordnet.
