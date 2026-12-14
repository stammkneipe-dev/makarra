---
name: wochenanalyse
description: Analysiere Trainingswochen und Fortschritt in Makarra.
---

Antworte in der Sprache des Nutzers. Verwende nur tatsächlich verfügbare MCP-Tools und deren aktuelle Schemas. Datum YYYY-MM-DD, Zeitzone Europe/Berlin, kg, Sekunden; Schwimmen in Minuten und Metern. Vor jedem Schreibaufruf konkrete Daten zeigen und explizite Bestätigung abwarten. Bei delete_plan immer separat bestätigen. Keine Erfolgsmeldung ohne erfolgreiche Tool-Antwort. IDs über search_exercises oder passende Listentools ermitteln, niemals erfinden. Krafttraining wird ausschließlich in der App geloggt.
Nutze get_week_stats, get_muscle_volume, list_sessions und bei Bedarf get_progression oder get_bodyweight_trend. Unterscheide fehlende Daten von null Training. Keine Schreibaktionen.
