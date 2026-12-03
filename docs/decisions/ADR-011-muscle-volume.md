# ADR-011 Muskelgruppen-Volumen und geschätztes 1RM

## Kontext

Der Katalog hat 7 grobe Gruppen (`muscle_group`) und verwirft die Sekundärmuskeln des Snapshots. Unter `arms` stecken Bizeps, Trizeps und Unterarme, unter `legs` vier Gruppen. Nutzer wollen Sätze pro Muskel und ein geschätztes 1RM. Issue #71.

## Entscheidung

- 11 Gruppen in `src/domain/muscles.ts` (`MUSCLES`, feste Reihenfolge): chest, back, shoulders, biceps, triceps, forearms, quads, hamstrings, glutes, calves, abs. `SOURCE_MUSCLES` ordnet die 17 Werte von free-exercise-db zu und hat nur diesen Besitzer.
- Gespeichert als JSON in `exercises.muscles` (`[{muscle, role}]`), Standard `[]`. `scripts/seed-exercises.mjs` erzeugt die Füllmigration aus dem gepinnten Snapshot `fe40028d` und `data/exercise-muscles.overrides.json`. Ein Override setzt den Primärmuskel, der alte Primärmuskel bleibt sekundär.
- Fraktionale Zählung: primär 1, sekundär 0,5, pro Übung und Gruppe das Maximum. `forearms`, `calves`, `abdominals` und `lower back` zählen als Sekundärmuskel nicht, im Datensatz sind das meist Stabilisatoren.
- Jeder Arbeitssatz einer `strength`-Übung in einer Kraft-Session zählt. Cardio und Radfahrten nicht (ADR-005). Aufwärmsätze nicht (ADR-009): `src/db/muscle-volume.ts` hängt `WORK_SET_SQL` an, das e1RM der History rechnet nur über `sets`, nicht über `warmup_sets`. Die Domain sieht nur Arbeitssätze.
- Ohne Muskeln zählt nur ein `muscle_group`, der eine Taxonomie-id ist, dazu `core` als `abs`. Alles andere landet in `unassigned_sets`. Kein Raten.
- Vergleich: aktuelle Woche gegen den Schnitt der Wochen davor, ab der ersten Woche mit Kraftsätzen.
- Epley bis 12 Wiederholungen und über 0 kg bleibt die einzige 1RM-Formel (`src/domain/one-rep-max.ts`), angezeigt als „geschätzt“.
- Das Band 10–20 Sätze ist eine neutrale Orientierung ohne Wertung, nur im Detail der App.

## Abgelehnt

- Eigene Tabelle `exercise_muscles`: Ein Umbau von `exercises` nach dem Muster von 0007 leert Cascade-Kinder, ohne Cascade blockiert sie die Konto-Löschung.
- Volle Zählung der Sekundärmuskeln: überschätzt.
- Brzycki: bis 12 Wiederholungen kein Vorteil.
- Körperdiagramm: viele Assets, Farbe als einziger Träger, schwache Accessibility.

## Folgen

Zwei Migrationen, `GET /api/stats/muscles`, MCP-Tool `get_muscle_volume`, neue Felder ohne Bruch. Eigene Übungen bekommen Muskeln, wenn sie die Taxonomie nutzen (Folge-Issue).
