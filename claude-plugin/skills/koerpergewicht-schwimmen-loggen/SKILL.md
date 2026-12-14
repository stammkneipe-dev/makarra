---
name: koerpergewicht-schwimmen-loggen
description: Loggt ein Körpergewicht (Wiegen) oder eine Schwimmeinheit in Makarra — mit Bestätigung vor jedem Eintrag. Nutzen, wenn der Nutzer sagt „wiege heute 82,5 kg", „trag mein Schwimmen ein" oder sein Gewicht/eine Schwimmeinheit nachtragen will.
---

# Körpergewicht und Schwimmen loggen

Vor **jedem** Schreib-Aufruf dem Nutzer die genauen Werte zeigen und seine Bestätigung abwarten. Nur nach erfolgreichem Werkzeug-Ergebnis Erfolg melden; bei Fehler die Fehlermeldung (Code und Text, ggf. vorhandene ID) dem Nutzer zeigen, nichts als eingetragen behaupten.

## Körpergewicht: `log_bodyweight`

- `weight_kg` (30–300 kg), `measured_on` (`YYYY-MM-DD`, Europe/Berlin), `notes` optional.
- Nur ein Eintrag pro Tag: Ein zweiter Eintrag am selben Tag wird mit Fehlercode `conflict` **abgewiesen**, die Antwort enthält die ID des vorhandenen Eintrags. Es gibt kein Ersetzen und kein MCP-Werkzeug zum Ändern oder Löschen eines Wiegen-Eintrags. Der Nutzer muss Wert oder Datum anpassen — oder den Eintrag in der App ändern.
- Beispiel (nach Bestätigung):

```json
{ "weight_kg": 82.5, "measured_on": "2026-12-14", "notes": "morgens nüchtern" }
```

- Erfolg sieht so aus: „Logged 82.5 kg on 2026-12-14." Erst dann bestätigen.

## Schwimmen: `log_swim`

- Pflicht: `duration_min` (ganzzahlig 1–600), `performed_on` (`YYYY-MM-DD`).
- Optional: `distance_m` (ganzzahlig, 0–100000), `pool_length_m` (üblicherweise 25 oder 50; das Schema erlaubt 10–100; `null` oder weglassen = Freiwasser/unbekannt), `kcal` (ganzzahlig 0–10000 oder `null`), `notes`, `client_request_id`.
- `client_request_id` bei jedem Loggen mitgeben (eindeutige ID, z. B. UUID): Wird dieselbe ID wiederholt, antwortet das Werkzeug „Swim already logged." mit der vorhandenen Einheit und legt **kein** Duplikat an. So ist ein Wiederholen nach Timeout gefahrlos.
- Beispiel (nach Bestätigung):

```json
{
  "duration_min": 40,
  "distance_m": 1500,
  "pool_length_m": 25,
  "performed_on": "2026-12-14",
  "client_request_id": "z. B. eine frische UUID"
}
```

## Grenzen

- Ein Krafttraining kann per MCP **nicht** geloggt werden — es gibt kein Werkzeug dafür (weder für Sitzungen noch Sätze). Dem Nutzer sagen, dass er das in der Makarra-App eintragen muss, statt etwas zu behaupten.
- Keine IDs erfinden: Für `log_swim`/`log_bodyweight` braucht man keine vorhandenen IDs. Datumsangaben wie „heute" immer in ein konkretes `YYYY-MM-DD` (Europe/Berlin) auflösen und in der Bestätigung zeigen.
