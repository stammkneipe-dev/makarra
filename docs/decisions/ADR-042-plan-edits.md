# ADR-042 Laufende Trainingspläne bearbeiten

## Kontext

Routinen und Programme erzeugen Termine für heute und die nächsten sechs Tage. Bisher ist ein Termin nur eine Zeile mit `planned_on`; Herkunft, Ursprungstag und manuelle Änderungen stehen nirgends. Ein Datums-PATCH verschiebt ihn ohne Regeln, und jeder Generatorlauf darf offene Termine löschen, umnummerieren oder mit neuen Übungen überschreiben. Damit gehen eine Verschiebung, ein bearbeiteter Satz oder ein gerade gestartetes Training beim nächsten Lauf verloren. Außerdem können zwei Geräte denselben Stand überschreiben, und ein gestartetes Training auf Gerät A ist für Gerät B nur ein `planned`.

Die Prüfung (`makarra-trainingsplan-review.md`) verlangt: Ursprung und Termin getrennt, einmaliges Verschieben je Einheit, dauerhaftes Ändern der Serie, Vorschau vor Anwendung, Konflikte statt Überschreiben, Schutz gestarteter Einheiten und Erhalt von Historie, Skip, Fortschritt, dynamischen Gewichten und A/B-Folge.

## Entscheidung

- **Herkunft und Ursprung persistieren** (`migrations/0046_plan_edits.sql`): `plans.origin_on`, `origin_weekday`, `edited_at`, `started_at`, `cancelled_at`. Die API liefert `origin` als `manual | routine | program` mit `origin_on`, `origin_weekday` und `moved`. Ein einmaliges Verschieben ändert nur `planned_on`; der Ursprung bleibt als verarbeiteter Tag in `routine_runs`/`program_run_days` stehen, und der Zieltag wird ebenfalls als verarbeitet eingetragen. So erzeugt der Generator keinen Ersatztermin.
- **Revision statt letzter Schreiber gewinnt**: `updated_at` ist die Revision. `PATCH /api/plans/{id}` akzeptiert `expected_updated_at`; ein abweichender Wert ist `409` mit `details.reason = "stale"`. Änderungen an `planned_on` oder `exercises` laufen in einem Batch mit einem Guard, der bei einer Revision oder einem zwischenzeitlichen Start den ganzen Batch zurückrollt (`plan_apply_guards`, in derselben Transaktion wieder gelöscht).
- **Start/Abbruch als geräteübergreifendes Signal**: `POST /api/plans/{id}/start` setzt `started_at`, `POST …/cancel` löscht es und setzt `cancelled_at`. Ein gestarteter Termin verweigert Verschieben, Übungsänderung und Löschen mit `409 started`. `planned` allein schützt nicht; ein Offline-Entwurf sperrt nur lokal, und ein alter Client kann einen anderswo gestarteten Termin nicht kennen (dokumentierte Grenze).
- **Eine Einheit bearbeiten**: `PATCH` nimmt optional eine vollständige Übungsliste (gleiches Format wie `POST /api/plans`), prüft sie über dieselben Satz- und Katalogregeln und tauscht sie atomar. Der Plan wird als Ausnahme markiert (`edited_at`), der Ursprung bleibt.
- **Serie anpassen statt Termine löschen**: `POST /api/plan-series/preview` und `/apply` für eine Routine (`template_id`) oder einen Programmlauf (`program_run_id`). Änderungen sind `weekdays` oder `exercises` (aus einer Einheit). Die Vorschau ist lesend und listet `move`, `edit`, `skip`, `keep` mit Gründen (`today`, `past`, `started`, `edited`, `status`, `unchanged`) und `conflicts`. Angewendet wird nur mit derselben `revision`; sonst `409 stale_preview`. Konflikte sind `409 series_conflict`. Unberührte offene Termine ab morgen werden angeglichen, Ausnahmen behalten Datum, Nummer und Inhalt.
- **Woche oder dauerhaft**: Ein optionales `week_start` (ISO-Montag) beschränkt Vorschau und Anwendung auf genau diese Woche, ohne Vorlage oder Lauf zu ändern; die aktuelle Berliner Woche ist erlaubt, ältere nicht. Ohne `week_start` ist die Änderung dauerhaft. Eine Woche erzeugt nie einen neuen Termin, sie verschiebt, bearbeitet und überspringt nur vorhandene.
- **Frequenz einmalig reduzieren**: `skip_plan_ids` lässt Termine bewusst aus. Sie werden `skipped`, verbrauchen kein A/B-Training und fallen aus der Konfliktprüfung. Der Ursprungstag bleibt verarbeitet.
- **Dauerhafte Wochentagsänderung schreibt den Ursprung um**: Nach dem ersten Wechsel steht der Ursprung auf dem neuen Tag. Ein zweiter Wechsel kartiert sonst von einem Wochentag, der nicht mehr in der Liste steht. Einmalige und Wochenänderungen lassen den Ursprung stehen.
- **Generatoren respektieren Ausnahmen**: `programSchedule` reserviert Nummern geschützter Termine und nummeriert oder löscht sie nie. `PATCH /api/program-runs` und das Beenden eines Laufs löschen nur ungeschützte offene Termine. Eine dauerhafte Wochentagsänderung trägt die neue Woche als verarbeitet ein, damit die aktuelle Woche keine zusätzliche Einheit bekommt.
- **Übungsersatz im Lauf**: Die Workout-Kopie des Laufs übernimmt an der A/B-Position die neue Liste, ein neuer `program_run_exercises`-Zustand bekommt eigene Zielwerte mit `fail_streak = 0` und ohne Gewicht der alten Übung, und der alte Zustand geht nur, wenn kein Workout ihn mehr nutzt. Fortschritt und Abfolge bleiben.
- **Feature-Erkennung**: `GET /api/plan-editing` antwortet auf dem neuen Worker mit Fähigkeiten (`version`, `start`, `cancel`, `move`, `edit_exercises`, `series_preview`, `series_apply`, `week_scope`, `revision`). Ein alter Worker antwortet `404`; die Apps behalten dann ihre bisherigen Aktionen und blenden die neuen aus.

## Abgelehnt

- **Nur ein Datums-PATCH**: er kennt keine Serie, keine Revision und keinen gestarteten Termin.
- **Löschen und neu anlegen**: verliert Id, Historie, Skip, Fortschritt und A/B-Folge und macht doppelte Termine leichter.
- **`planned` als Start-Signal**: jeder vorausgeplante Termin wäre „gestartet“. Nur ein echter Start ist ein Start.
- **Vorschau im Client aus dem lokalen Kalender**: der Client kennt Ausnahmen und verarbeitete Tage nicht; die Vorschau käme nicht aus derselben Wahrheit wie die Anwendung.
- **Überschreiben bei Konflikt**: dann verschwindet eine gerade bearbeitete oder gestartete Einheit.
- **Wochenänderung als Template-Änderung**: sie soll nur die eine Woche ändern; Vorlage und Lauf bleiben.
- **Frequenzreduktion durch Löschen**: Skip erhält den Fortschritt und markiert den Tag als verarbeitet.

## Folgen

- `Plan` hat vier optionale Felder mehr (`origin`, `started_at`, `cancelled_at`, `edited_at`); alte Apps ignorieren sie.
- Fünf neue Routen, `openapi.json` ist neu erzeugt, `PLAN.md` beschreibt sie.
- Ein gestarteter Termin auf einem alten Client bekommt beim Speichern ein `409`; die App lädt neu.
- Der Guard-Tabelle `plan_apply_guards` bleibt leer; sie existiert nur für die atomare Revisionsprüfung.
- Konservative Migration: `origin_on = planned_on` (oder der noch verknüpfte verarbeitete Tag), `edited_at = updated_at`, wenn sich eine Zeile seit dem Anlegen geändert hat. Unklare Altbestände gelten als Ausnahme und werden von Serien nicht angefasst.
