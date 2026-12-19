# ADR-040: Coach mit nativen Werkzeugaufrufen

`runTools` aus `openai` ersetzt das selbst geparste JSON-Protokoll aus ADR-039.
Die Typen des Vercel AI SDK 6 und 7 scheitern an `exactOptionalPropertyTypes` und
den Worker-Bibliotheken. Der OpenAI-Client nutzt das kompatible Protokoll am konfigurierten
Endpunkt (DeepSeek über Vercel), keinen OpenAI-Dienst.
Keine Wiederholungen oder Ersatzmodelle. Vor jedem Modellaufruf prüft der Worker die Einwilligung.

Der Agent liest über die lokale MCP-Auswahl ohne Besitzerparameter. Er darf Änderungen
nur vorschlagen. Individuelle Trainingstage nutzen dieselbe Prüfung wie `create_plan`.
Nach Bestätigung schreibt D1 die Tage gemeinsam. Die Apps zeigen dafür die bestehende
Karte „Training einplanen“. `edit_plan` ersetzt nach Versionsprüfung die Übungen
eines geplanten Einzeltrainings. Ein Wochenentwurf ist kein dauerhaft laufendes Programm.
