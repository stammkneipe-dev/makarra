# ADR-034 Trainingsimport aus fremden Apps

Status: vorgeschlagen, 2026-12-15

## Kontext

Wer von einer anderen Trainings-App wechselt, will seinen Verlauf mitnehmen (#286). Diese Apps bieten keine offene API für fremde Konten, aber CSV-Exporte: Hevy, Strong und FitNotes schreiben je Satz eine Zeile. Ein Import muss Namen dem Katalog zuordnen (der Export kennt Makarras Übungs-IDs nicht), darf beim zweiten Upload derselben Datei nichts verdoppeln, und das Web-Dashboard ist der erste Ort dafür, bevor die App es kann.

## Entscheidung

- **Eine Quelle, ein Parser.** `src/domain/import/hevy.ts`, `strong.ts` und `fitnotes.ts` lesen je eine Zeile pro Satz. Die Kopfzeile entscheidet die Quelle (`exercise_title` Hevy, `Exercise Name` + `Set Order` Strong, `Exercise` + `Category` FitNotes), das Upload-Formular kann sie überstimmen. Unbekannte Spalten werden ignoriert, fehlende Pflichtspalten sind ein 400 mit deutscher Meldung.
- **Exakte Spalten, Stand 2026-12:**
  - Hevy: `title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type,weight_kg,reps,distance_km,duration_seconds,rpe`. Pflicht: `title`, `start_time`, `exercise_title`, `set_index`. `set_type=warmup` trennt Aufwärmsätze.
  - Strong: `Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes,RPE`. Neuere Versionen schreiben `Weight (kg)`, `Distance (meters)` und `Duration (sec)`; beide Schreibweisen werden gelesen. Pflicht: `Date`, `Exercise Name`, `Set Order`.
  - FitNotes: `Date,Exercise,Category,Weight (kg),Weight (lbs),Reps,Distance (km),Distance (mi),Time,Notes`. Pflicht: `Date`, `Exercise`. FitNotes hat keine Workout-ID, ein Kalendertag ist eine Einheit.
- **Kein CSV-Paket.** `src/domain/import/csv.ts` ist ein handgeschriebener RFC-4180-Leser (Anführungszeichen, doppelte Anführungszeichen, Kommas und Zeilenumbrüche im Feld, CRLF, BOM) mit eigenen Tests. Eine Abhängigkeit für rund 40 Zeilen wäre teurer als sie selbst.
- **Einheiten.** Strong exportiert nur Kilogramm (so dokumentiert es Hevy für denselben Dateityp), Hevy schreibt `weight_kg`, FitNotes hat kg- und lbs-Spalten. Distanzen haben eine Spalte je Einheit; Strongs nackte `Distance` gilt als km, weil die Datei keine Einheit nennt.
- **Zuordnung im Review.** Erst exakter Katalogname (`name` oder `name_de`), dann `nameKey`-Normalisierung aus `own-exercise.ts` (Kleinbuchstaben, Umlaute, Akzente, Satzzeichen). Ungematchte Namen listet die Review-Seite mit Vorschlägen; der Nutzer wählt eine Katalog- oder eigene Übung per datalist oder lässt das Feld leer zum Überspringen. Erst der Commit schreibt Training. Ein gewählter Name, den der Katalog nicht kennt, kommt als Fehler zurück zur selben Seite, ohne den Batch zu verlieren.
- **Zwischenspeicher.** `import_batches` hält die hochgeladene CSV zwischen Review und Commit: `user_id`, Quelle, Dateiname, Text, Ablauf nach einer Stunde. Jede Abfrage bindet `user_id`, der Commit löscht den Batch. Die Datei bleibt in D1 beim Nutzer; Makarra ruft für den Import keinen fremden Dienst auf.
- **Idempotenz.** `imported_workouts (user_id, source, dedupe_key)` ist der Schlüssel, `dedupe_key` der SHA-256 von Quelle und Quell-Identität: Hevy `start_time|title`, Strong `Date|Workout Name`, FitNotes Datum. Die Session und ihre Idempotenzzeile landen in einem D1-Batch, der bei Konflikt ganz zurückrollt; der Einzelweg prüft danach den Schlüssel und zählt die Einheit als übersprungen. `session_id` kaskadiert, eine gelöschte Einheit lässt sich also erneut importieren.
- **Sätze über die bestehende Übungsart** (`setKindOf`, ADR-005/016): Kraft speichert Wiederholungen und kg, Zeit `duration_s`, Cardio `duration_s`/`distance_m`. Fahrrad-Übungen passen nicht in eine Kraft-Einheit und werden übersprungen, ebenso 0-Wiederholungen ohne Dauer.
- **Web zuerst.** `/import` (GET), `/import/preview` und `/import/commit` (POST) mit Session-Cookie und gleichem Origin für jeden Schreibzugriff, höchstens 1 MB Text (der Worker erlaubt 2 MB), multipart-Datei oder eingefügter Text. MCP bleibt unverändert; die Routen sind keine JSON-API, also ändert sich `openapi.json` nicht.

## Abgelehnt

- Eigenes Import-Sitzungsmodell: importierte Einheiten sind normale `sessions_data`, damit App, Statistik, Export und Pläne sie ohne Sonderfall lesen.
- Dedupe über `client_request_id`: das Feld gehört den Clients; ein Import ist kein App-Retry.
- Automatisch eigene Übungen für unbekannte Namen anlegen (wie Hevy): das erzeugt Duplikatfluten. Das Review zeigt sie, der Nutzer entscheidet.
- Die Datei im Commit erneut mitschicken statt sie zwischenzuspeichern: Browser füllen Dateifelder nicht vor, ein verstecktes 1-MB-Feld wäre schlimmer als eine Zeile mit Ablauf.
- FitNotes-Notizen, Supersets oder RPE übernehmen: die App-Modelle haben dafür noch keinen Platz, und ein Import soll nichts erfinden.

## Folgen

- Migration `0031_workout_import.sql`, keine Änderung an bestehenden Tabellen.
- FitNotes verschmilzt mehrere Trainings eines Tages zu einer Einheit, weil die Datei keine Workout-ID hat.
- Der Review-Schritt läuft serverseitig; die App kann später dieselben Routen als JSON nachziehen.
- Importierte Einheiten tragen den Trainingsnamen der Quelle als Notiz (`Push Day`), FitNotes nur `FitNotes`.
