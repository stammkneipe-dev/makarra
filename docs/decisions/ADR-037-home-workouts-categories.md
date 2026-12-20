# ADR-037 Training zuhause, fertige Einheiten und Kategorien

Status: vorgeschlagen, 2026-12-19. Entwurf: [docs/design/home-workouts-categories.md](../design/home-workouts-categories.md).

## Kontext

Henry will Pläne ohne Studio, einzelne fertige Einheiten zum direkten Starten und Abschnitte in den Listen. Nutzerfeedback: zuhause reichen 10–15 Minuten, und wer keine Hanteln hat, will danach filtern. `programs.equipment` kennt nur `gym` und `dumbbells`; alte Apps dekodieren Programmlisten über `KnownElements` mit `equipment` als Tag.

## Entscheidung

- **`programs.equipment` bekommt `home`** (Tabellen-Neubau in Migration 0042). Alte Apps überspringen solche Programme still und sehen die Liste wie heute.
- **`requires`** auf Programmen und Einheiten: das Equipment der Übungen ohne `bodyweight`, kanonisch sortiert, abgeleitet. `null` zählt als `other`. Filter ist Teilmenge; optional serverseitig per `?available=`.
- **`categories`**: geschlossene Menge (`gym`, `dumbbells`, `home`, `full_body`, `upper_body`, `lower_body`, `core`, `mobility`), erster Eintrag ist der Abschnitt. Programme leiten `[equipment]` ab, Einheiten speichern sie. Labels und Reihenfolge besitzen die Apps; unbekannte IDs ignorieren sie.
- **`estimated_minutes`** abgeleitet aus Sätzen, Wiederholungen, Haltezeit und Pausen, auf 5 Minuten gerundet.
- **Fertige Einheiten** in eigenen Tabellen `ready_workouts*`, nur eingebaut. `POST /api/ready-workouts/:id/plan` legt einen normalen Plan an; Starten läuft über den bestehenden Plan-Weg.
- **Körperstellen schonen** ist Phase 3 mit eigenem ADR: neutrale Übungs-Metadaten, Auswahl nur auf dem Gerät, keine Diagnosen, Werte erst nach menschlichem Review.

## Folgen

- Drei Zuhause-Programme und fünf Einheiten nur mit Körpergewicht. Eine Mobility-Einheit braucht erst Dehnübungen im Katalog.
- Neue Apps brauchen `ProgramEquipment.home`, sonst fehlen die Programme weiter.

## Abgelehnt

- Eingebaute Templates mit `user_id NULL`: Neubau von `templates` und Ausschluss in Routinen, Export und jeder Template-Abfrage.
- Programm mit einer Einheit als Einzeltraining: Wochen, Deload und Läufe passen nicht.
- Server-Labels pro Kategorie: Übersetzungstabellen für wenige Wörter, die Apps ohnehin übersetzen.
- `equipment` durch `requires` ersetzen: bricht alte Apps, die `equipment` dekodieren.
