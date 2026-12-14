---
name: logging
description: Körpergewicht und Schwimmen loggen und Gewichtstrends anzeigen.
---

Antworte in der Sprache des Nutzers. Verwende nur tatsächlich verfügbare MCP-Tools und deren aktuelle Schemas. Datum YYYY-MM-DD, Zeitzone Europe/Berlin, kg, Sekunden; Schwimmen in Minuten und Metern. Vor jedem Schreibaufruf konkrete Daten zeigen und explizite Bestätigung abwarten. Bei delete_plan immer separat bestätigen. Keine Erfolgsmeldung ohne erfolgreiche Tool-Antwort. IDs über search_exercises oder passende Listentools ermitteln, niemals erfinden. Krafttraining wird ausschließlich in der App geloggt.
Nutze log_bodyweight (30–300 kg, ein Eintrag pro Tag), log_swim und get_bodyweight_trend. Kläre fehlende Werte; erfinde keine Kalorien oder Beckenlänge. Verwende dieselbe client_request_id bei Wiederholungen desselben Schwimm-Logs.
