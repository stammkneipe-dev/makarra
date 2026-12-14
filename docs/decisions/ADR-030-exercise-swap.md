# ADR-030 Übung im laufenden Training tauschen

## Kontext

Issue #276: Ist eine Maschine besetzt, will der Nutzer die Übung im laufenden Training ersetzen, statt zu warten. Das Training ist ein Draft auf dem Gerät; erst beim Beenden geht ein `POST /api/sessions` mit den erledigten Sätzen raus. Der Plan bleibt dabei unverändert, aber eine geplante Übung kann nach dem Tausch nur noch teilweise erledigt sein. Der Programmlauf zählt eine erledigte Plan-Session über `advanceRun` weiter: weniger Sätze als das Ziel ergeben `missed`, also einen Fehlschlag oder Deload für die Originalübung. Das wäre falsch, denn der Nutzer hat die Übung absichtlich gewechselt, nicht das Ziel verfehlt.

## Entscheidung

- **Ranking als reine Funktion**: `similarExercises(current, catalog, history)` in `src/domain/similar-exercises.ts`. Es braucht dieselbe Übungsform (Wiederholungen, Halten, Cardio; Bike nie), mindestens einen gleichen Hauptmuskel aus `src/domain/muscles.ts` (ohne `muscles` fällt der grobe `muscle_group` ein), nicht die Übung selbst und nichts Archiviertes. Sortiert wird nach Anzahl gemeinsamer Sekundärmuskeln absteigend, dann Geschichte (schon trainiert vor nie, zuletzt benutzt zuerst), dann Name und Id als stabiler Gleichstand.
- **API ist der Besitzer des Rankings**: `GET /api/exercises/{id}/similar?limit=` liefert `suggestions` in der Sprache der Anfrage (ADR-019). Jeder Vorschlag ist die volle `Exercise` plus `shared_secondary` und `last_used_on` (Tag der letzten Session, aus `session_exercises`/`sessions_data`). Zod liest Query und Antwortgrenze.
- **Apps offline**: Online fragen iOS und Android die API. Scheitert die Anfrage, filtert die App ihren gespeicherten Katalog nur nach gleichem Hauptmuskel und gleicher Art (iOS `ExerciseCatalogStore`, Android `MirrorRepository`); das Ranking wird nicht in der App nachgebaut. Die Suche im Sheet geht immer über den ganzen Katalog.
- **Nur gleiche Satzart**: Ein Tauschziel muss dieselbe Satzart haben wie der laufende Eintrag (Wiederholungen, Halten, Cardio); Bike nie. Sonst lehnt die Swap-Funktion ab, und das Sheet listet nur passende Übungen, auch in der Suche. Der Server prüft die Satzart beim POST, aber ein Reps-Satz auf einer Zeitübung würde still als Halten gespeichert.
- **Tausch ändert nur den Draft**: Ist noch kein Satz erledigt, wird der Eintrag an Ort und Stelle ersetzt (gleiche Draft-Id). Sonst behält die Originalübung ihre erledigten Sätze, und die offenen Sätze mit ihren Zielen übernimmt ein neuer Eintrag an ihrer Stelle. Der neue Eintrag übernimmt die Supersatz-Nummer an der Stelle des alten, der erledigte Teil verlässt den Supersatz (`superset = null`) und rückt vor das erste Gruppenmitglied: so bleibt die Gruppe lückenlos und bei höchstens vier Mitgliedern, wie der Server es verlangt (ADR-012). Ein lokales `roundOffset` am verschobenen Eintrag hält seine Runden an den Partnern ausgerichtet; es geht nie an die API. Ein laufender Stopwatch folgt seinem Satz. Tauscht der Nutzer zurück zur ersetzten Übung, werden die Sätze wieder in den Originaleintrag zusammengeführt und der Marker gelöscht. Plan, Vorlage und Programm werden nicht angefasst.
- **Programmlauf**: `PATCH /api/plans/{id}` darf zusätzlich `swapped_exercise_ids` tragen (optional, nicht gespeichert). `advanceRun` behandelt diese Übungen wie `absent`: Gewicht und Fehlschlag-Serie bleiben, die neue Übung geht nicht in die Progression ein. Alte Apps senden das Feld nicht und verhalten sich wie bisher.
- **Keine Migration**: Es wird nichts Neues gespeichert. Der Swap lebt im gespeicherten Draft und in der Session (beide Übungen); die Marker-Liste reist im Plan-PATCH bzw. im Android-Outbox-Payload mit.

## Abgelehnt

- **Ranking in jedem Client doppeln**: zwei Implementierungen würden auseinanderlaufen; die API hat die Muskeln, Geschichte und Namen schon.
- **Den Plan umschreiben**: der Tausch gilt nur für dieses eine Training; Progression und nächste Planung bleiben bei der geplanten Übung.
- **Erledigte Sätze verwerfen oder unter die neue Übung buchen**: die Historie müsste dann der falschen Übung Sätze zuschreiben.
- **Eine Swap-Tabelle oder -Spalte (Migration)**: der Draft und die Session tragen schon alles; nur die Progression braucht den Hinweis für einen Moment.
- **Teilweise erledigte Originalübung als `missed` zählen**: bestraft eine bewusste Entscheidung im Gym.

## Folgen

- Ein `PlanPatch` hat ein Feld mehr. Alte Apps ignorieren die Antworten; alte Worker lehnen das Feld ab, deshalb senden die Apps es nur nach einem Tausch.
- Offline sieht Android und iOS eine einfache Hauptmuskel-Liste statt des Rankings; sobald die Verbindung da ist, liefert die API die volle Reihenfolge.
- iOS-UI-Tests laufen gegen den Demo-Modus, der Katalog und ähnliche Übungen jetzt auch beantwortet.
