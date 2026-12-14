---
name: wochenauswertung
description: Wertet Trainingswoche(n) aus Makarra aus — Sitzungen, Zielerreichung, Körpergewicht, Fortschritt. Nur lesen, keine Daten ändern. Nutzen bei Fragen wie „Wie war meine Woche?", „Habe ich mein Ziel erreicht?" oder „Leg mit den Makarra-Werkzeugen meine Trainingsstatistik dieser Woche vor."
---

# Wochenauswertung (nur lesen)

Nur Lese-Werkzeuge aufrufen. Keine Schreib-Werkzeuge in dieser Skill verwenden.

## Vorgehen

1. `get_week_stats` mit passendem Zeitraum (z. B. `weeks: 1` für die aktuelle Woche, `weeks: 8` für einen längeren Blick). Antwort enthält Sitzungen pro ISO-Woche (Montag–Sonntag, Europe/Berlin) und ob das Wochenziel erreicht wurde.
2. Bei Bedarf ergänzen:
   - `get_bodyweight_trend` — Körpergewicht der letzten Wochen mit Veränderung und Trend (kg/Woche). Nur nennen, wenn der Nutzer Gewicht wissen will.
   - `list_sessions` — einzelne Sitzungen (`limit` 1–100, `type` optional `strength`/`bike`/`swim`, paginieren mit `before`). Über MCP werden Schwimmeinheiten immer mitgeliefert (das Werkzeug erzwingt `include: "swim"`).
   - `list_plans` mit `from`/`to` — geplante, erledigte oder übersprungene Einheiten im Zeitraum.
   - `get_program_progress` — falls ein Programm läuft: Fortschritt und nächstes Training.
   - `get_progression`, `get_muscle_volume`, `get_personal_best`, `get_exercise_progression` — nur auf konkrete Nachfrage zu Verlauf, Muskelvolumen oder Bestleistung.
3. Antwort auf Deutsch, kurz: Sitzungen diese Woche, Ziel erreicht ja/nein, auffällige Punkte (z. B. Plan erledigt/übersprungen), keine erfundenen Zahlen. Nur Werte nennen, die ein Werkzeug zurückgegeben hat.

## Grenzen

- Diese Skill ändert nichts. Zum Loggen von Körpergewicht oder Schwimmen die Skill `koerpergewicht-schwimmen-loggen` nutzen, für Pläne und Programme `plan-und-programm-erstellen`.
- Ein Krafttraining kann per MCP gar nicht eingetragen werden — es gibt kein Werkzeug dafür. Wer eine Einheit nachtragen will, muss das in der Makarra-App tun.
- `owner` nur setzen, wenn der Nutzer ausdrücklich das geteilte Log einer anderen Person auswerten will und die Werkzeugantwort das hergibt.
