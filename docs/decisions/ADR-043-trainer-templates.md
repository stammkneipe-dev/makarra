# ADR-043 Private Planvorlagen für Trainer

Status: vorgeschlagen, 2026-12-21

## Kontext

Eine Traineranfrage nach ADR-033 kann den Zugriff auf Trainingsdaten oder einzelne Termine erlauben. Wer einen allgemeinen Achtwochenplan weitergibt, braucht diese Rechte nicht. Mehrere Personen sollen dieselbe Vorlage unabhängig voneinander nutzen können.

## Entscheidung

Migration `0047` speichert die Vorlage unter der Nutzer-ID des Trainers. `trainer_templates.definition` enthält Titel, Hinweise, Wochen, Häufigkeit und eine geordnete Liste von Einheiten. Der Editor übernimmt die Grenzen der Programme. Er erlaubt Kraftübungen mit Wiederholungen aus dem öffentlichen Katalog. Jede Übung hat über alle Einheiten hinweg dieselben Zielwerte, weil ein Programmlauf pro Übung nur einen Zustand kennt.

Für jede Person erzeugt der Trainer einen eigenen Link. `trainer_template_links` hält den Stand beim Teilen, den SHA-256-Hash des zufälligen Codes und das Ablaufdatum. Die UUID zum Zurückziehen gibt keinen Zugriff auf die Kopie. Der Link ist sieben Tage gültig. Wer ihn weiterleitet, erlaubt auch anderen angemeldeten Personen die Vorschau. Die erste Annahme durch ein fremdes Konto verbraucht den Link.

`GET /share/accept` nutzt den Rückweg nach der Anmeldung aus ADR-015. Die Vorschau zeigt den Anzeigenamen des Trainers und den vollständigen Plan. Die Annahme erfordert eine Sitzung und `POST /trainer/import` mit passendem Origin. Direkt vor der Kopie prüft der Worker den Katalog erneut. Der D1-Batch prüft mit dem Mechanismus aus ADR-042, dass der Link noch offen ist und einem anderen Konto gehört. Er löscht den Link und legt Programm, Einheiten und Übungen gemeinsam an. Bei einem Fehler rollt D1 alle Schritte zurück.

## Folgen

- Die Kopie gehört dem Empfänger. Sie steht in `GET /api/programs`. Die Annahme erzeugt weder einen Lauf noch einen Termin oder ein Keto-Tupel.
- `suggested_weight_kg` ergänzt die Programmübung. Beim Start hat ein ausdrücklich gesetztes Gewicht Vorrang. Ohne Vorgabe aus der Vorlage greift der bisherige Verlauf. Ältere Clients können das neue Feld ignorieren.
- Änderungen an der Vorlage lassen offene Links und gespeicherte Kopien unverändert. Der Trainer kann jeden offenen Link zurückziehen. Ein neuer Link teilt die neue Fassung.
- Der Kontoexport enthält die eigenen Vorlagen. Der tägliche Bereinigungslauf löscht abgelaufene Links samt Inhalt. Die Kontolöschung entfernt Vorlagen und Links über Fremdschlüssel. Bereits übernommene Programme bleiben bei den Empfängern.
