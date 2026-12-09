# `:core:health`

Health Connect, hinter `HealthSink` und `HealthSource` aus `:core:model` (ADR-022). Die Uhr schreibt hier nicht.

- `HealthRecords`: reine Abbildung von Domänenwerten auf Health-Connect-Sätze, ohne Client getestet.
- `HealthAccess`: verfügbar, nicht freigegeben oder freigegeben mit Typen. Einmal pro Bildschirm gelesen.
- `HealthConnectSink`: schreibt nur freigegebene Typen und wirft nie.
- `HealthConnect`: der dünne Adapter über `HealthConnectClient`.
