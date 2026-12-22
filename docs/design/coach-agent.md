# KI-Coach

[ADR-039](../decisions/ADR-039-ai-coach.md) beschreibt Kosten, Anbieter und Datenschutzentscheidung.

## Betrieb

Migration `0045_ai_coach.sql`. Phase A ist standardmäßig aus. Der Worker liest `COACH_ENABLED=true`, `COACH_ALLOWLIST` (Nutzer-IDs, kommagetrennt, oder `*` für alle angemeldeten Konten; Tages- und Gesamtlimit gelten weiter), `COACH_BASE_URL=https://ai-gateway.vercel.sh/v1`, `COACH_MODEL=deepseek/deepseek-v4.1-flash` und das Secret `COACH_API_KEY`. Den Schlüssel im Gateway auf Token Pass beschränken, bezahlten Ausweichbetrieb sperren. Kein Schlüssel in Apps, URLs oder Logs.

OpenRouter oder OpenCode Go: URL, Schlüssel und Modell wechseln. Die HTTPS-Basis-URL identifiziert das Anbieterprofil. Bei unbekannten Hosts erscheinen Host, unbekannte Region und Link zum Anbieter. Vor Freigabe Angaben und Datenschutzerklärung prüfen. Vercel: Vercel Inc., USA, Inferenz über Wafer, keine Speicherung oder Nutzung zum Training.

## Ablauf

Kraft und Einstellungen öffnen denselben Chat. Die lokale Empfehlung bleibt verfügbar. Die Karte „Diesen Plan starten“ startet ein Programm. Ein Wechsel beendet den angezeigten Lauf und ist wie Beenden und Löschen rot. Ein fertiges Einzeltraining ergibt einen Plan für ein Datum. Offline führt eine Schaltfläche zu `/mcp-setup`.

Der KI-Coach wird seit der Einführung direkt nach dem Health-Schritt angeboten („Wie willst du planen?“). Wer den Coach wählt, stimmt zu und die App sendet einen Kickoff statt einer eigenen Nachricht: `POST /messages` mit `{"id":"<UUID>","message":"","kickoff":"onboarding"}`. Der Worker ersetzt die leere Nachricht durch eine feste Anweisung (der Client schickt nie Prompttext), die die Themenprüfung besteht und das Modell einen Auftakt erzeugen lässt: Es fragt nach Trainingshäufigkeit, Ziel und Ort/Geräten. Der Auftakt zählt normal gegen die Limits und wird mit leerer Nutzernachricht im Verlauf gespeichert. Danach läuft der Chat wie gewohnt bis zur Karte „Diesen Plan starten“. Ohne Zustimmung, offline oder bei erschöpften Limits zeigt die App die Selbst-Planung an.

Alle Pfade unter `/api/coach` verwenden Bearer-Auth oder die Sitzung (Schreibzugriffe mit gleicher Origin). Antworten sind privat und werden nicht gecacht. Keine Änderungen an bestehenden Routen.

| Methode und Pfad                  | Inhalt                                                                                                                                            |
| --------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------- |
| `GET /status`                     | `available`, `remaining`, `consent`, `provider` mit `id`, `name`, `region`, `privacy`, `zdr`                                                      |
| `PUT /consent`                    | `{"provider":"https://ai-gateway.vercel.sh/v1"}` nach ausdrücklicher Zustimmung                                                                   |
| `DELETE /consent`                 | Einwilligung, Verlauf und Karten entfernen                                                                                                        |
| `GET /history`, `DELETE /history` | Letzte 20 Nachrichtenpaare bzw. gesamten Verlauf und Karten löschen                                                                               |
| `POST /messages`                  | `{"id":"<UUID>","message":"…","onboarding":{"frequency":2,"equipment":"Gym","target":2}}`; `onboarding` optional; `kickoff:"onboarding"` optional |
| `POST /confirm`, `POST /dismiss`  | `{"token":"<UUID>"}`; nie Aktionsparameter vom Client                                                                                             |

Die Nachrichten-ID verhindert eine zweite Reservierung. D1 prüft in einem bedingten INSERT das rollende Minutenlimit (5), das Tageslimit (50) und die globale Grenze (1.000, jeweils Europe/Berlin). Maximal 1.000 Zeichen. Auch abgelehnte und fehlgeschlagene Anfragen verbrauchen einen Platz. Der tägliche Cron entfernt Nutzungsdaten nach zwei Tagen und abgelaufene Karten. Die Kontolöschung greift über Fremdschlüssel.

Die Themenprüfung sieht nur die aktuelle Nachricht und ggf. die Einstiegsantworten. Nur ein ausdrückliches Ja erlaubt den Hauptaufruf. Sonst HTTP 200 mit einer kurzen Absage in der Sprache der Anfrage, auf Deutsch: „Da bin ich raus – ich kümmer mich nur um dein Training, deine Pläne und Makarra.“ Keine Werkzeuge. Die letzten vier Gesprächspaare kommen ausschließlich aus D1. Der Prompt erklärt Nutzerdaten für nicht weisungsbefugt. Bis zu fünf Werkzeugrunden, 16 Ausgabetokens für die Prüfung, 900 je Hauptaufruf, 20 Sekunden Timeout je Aufruf.

`src/mcp/ai-reads.ts` führt ausschließlich freigegebene Lesewerkzeuge mit dem Benutzer aus der Authentifizierung aus. `owner` und `list_athletes` gehören nicht zum Protokoll. Die Zod-Schemata akzeptieren nur bekannte Aktionsfelder. Der Worker prüft IDs gegen eigene Programme, Läufe, Einheiten, Pläne und den Katalog. Änderungen betreffen den Lauf, nicht die Vorlage. Ein Übungstausch setzt das Arbeitsgewicht zurück. Notizen werden an die Einheit angehängt.

Antwort: `{"kind":"reply","text":"…","card":null}` oder eine Karte mit `kind`, `summary`, `destructive`, `token`. Der Server erzeugt die Zusammenfassung aus geprüften Argumenten. D1 speichert den Token-Hash, Ablauf nach 15 Minuten. Ein bedingtes UPDATE beansprucht die Karte genau einmal; danach prüft der Worker Ziel und Lauf erneut. Erfolgreiche Wiederholungen liefern nur die Quittung. Bei Abbruch zwischen Beanspruchung und Quittung zuerst den Trainingsstand prüfen, keine automatische Wiederholung. Veraltete Karten: 409.

`coach_offline` (HTTP 503) enthält `reason` und `retryAfter` in Sekunden. `daily_limit` für lokale Begrenzung, `provider_limit` für 402/403/429, `provider_error` für andere Fehler einschließlich Timeout und Netzwerk. Auch ein Fehlerobjekt in HTTP 200 zählt. 400/401/404 erzeugen ein Konfigurationssignal nur mit Statuscode. Betreiber prüft Schlüssel bzw. Modell. Keine Antworttexte oder Secrets loggen.

## Entwurf für stammkneipe-privacy (nicht veröffentlicht)

**Freiwilliger KI-Coach.** Nur mit deiner ausdrücklichen Einwilligung (Art. 6 Abs. 1 lit. a und Art. 9 Abs. 2 lit. a DSGVO) übermitteln wir deine Nachrichten, relevante Teile des Chatverlaufs und die für deine Frage benötigten Trainings- und Körperdaten (einschließlich Gesundheitsdaten wie Körpergewicht) sowie gegebenenfalls deine Angaben zu Trainingshäufigkeit, Geräten und Wochenziel an Vercel Inc. in den USA. Vercel verarbeitet die Anfragen über das AI Gateway mit dem Unterauftragsverarbeiter Wafer, um Fragen zu beantworten und Trainingsänderungen vorzuschlagen. Der Anbieter speichert die Inhalte nicht und verwendet sie nicht zum Modelltraining. Makarra speichert Nachrichten und Antworten für 30 Tage. Du kannst den Chat löschen und deine Einwilligung im Chat jederzeit mit Wirkung für die Zukunft widerrufen. Beim Widerruf löschen wir den Verlauf und offene Vorschläge. Bereits bestätigte Trainingsänderungen bleiben erhalten. Ohne Einwilligung kannst du Makarra weiterhin ohne KI-Coach nutzen.
