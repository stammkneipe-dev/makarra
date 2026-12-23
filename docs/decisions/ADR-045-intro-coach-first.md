# ADR-045 KI-Coach zuerst in der Einführung

Status: vorgeschlagen, 2026-12-22

## Kontext

Die Einführung nach der Anmeldung lief bisher Willkommen → Häufigkeit → Erfahrung/Geräte → Health → Plan. Der KI-Coach stand erst auf der Planseite, nachdem die App schon drei Fragebogen-Schritte abgefragt hatte. Henry will den Coach deutlich früher anbieten, weil er der stärkste Grund für Makarra ist. Der Coach soll den Auftakt selbst erzeugen statt einer festen App-Textzeile; der Client darf dafür keinen Prompttext schicken. Gleichzeitig muss ein Nutzer ohne Coach (keine Zustimmung, offline, Limits) nie hängen bleiben.

## Entscheidung

- **Neue Schrittfolge**: Willkommen (kurz) → Health (unverändert) → „Wie willst du planen?“ mit zwei Wegen: „Mit KI-Coach planen“ (primär, empfohlen) und „Selbst planen“. Der Selbst-Weg bleibt Häufigkeit → Erfahrung/Geräte → Planvorschlag (lokale `ProgramSuggestion`), ohne neue Zielfrage. Der Coach-Eintrag auf der alten Planseite entfällt, weil er jetzt redundant ist.
- **Kickoff über `POST /messages`**: Ein optionales Feld `kickoff: "onboarding"` (nur hinzufügen, nichts umbenennen, nichts verpflichtend machen; alte Clients funktionieren weiter). Bei gesetztem Kickoff ersetzt der Worker die (leere) Nachricht durch eine feste Anweisung `KICKOFF` in `src/services/ai-coach.ts`. Diese Anweisung durchläuft die normale Themenprüfung, die Limits und den Verlauf; das Modell erzeugt den Auftakt (fragt nach Trainingshäufigkeit, Ziel und Ort/Geräten). Der Verlauf speichert den Auftakt mit leerer Nutzernachricht.
- **Nur nach Zustimmung**: Der Kickoff geht ausschließlich über den bestehenden Zustimmungsweg (`PUT /consent`, dann `POST /messages`). Nichts verlässt den Client vor der ausdrücklichen Zustimmung. Ohne Zustimmung oder bei `available=false`/offline/Limits zeigt die App „Selbst planen“ statt des Coach-Chats.
- **Wochenziel im Coach-Weg**: Der Coach-Weg schließt die Einführung ohne Wochenziel- oder Ausstattungs-Speicherung ab (nur als gesehen markiert). Häufigkeit, Ziel und Geräte erfährt der Coach im Chat; das Profil-Wochenziel bleibt auf dem Server-Standard, bis der Nutzer es in den Einstellungen setzt.
- **A11y**: Der neu gestaltete „Mit KI-Coach planen“-Button erfüllt den Kontrastcheck (weißer Text auf `kraftFill`-Orange mit 5,1:1), den das Audit zuvor auf der alten Planseite bemängelt hat.

## Abgelehnt

- **Fester App-Text als Auftakt**: Henry will einen modellerzeugten Auftakt; eine feste Zeile würde Sprachregister und Ton nicht treffen.
- **Kickoff als Pflichtfeld oder neue Route**: Bestehende Clients und der bestehende Vertrag blieben unberührt; eine neue Route würde Auth, Limits und Consent duplizieren.
- **Prompttext vom Client**: Der Client würde anweisenden Text schicken, den die Themenprüfung dann prüfen müsste; die feste Anweisung liegt deshalb im Worker.
- **Wochenziel aus dem Coach-Plan ableiten**: Die Start-Karte enthält keine Wochentage im Client; das Profil-Wochenziel aus der Chat-Häufigkeit abzuleiten, wäre geraten und bleibt eine spätere Entscheidung.

## Folgen

- Der Coach ist ab dem dritten Schritt sichtbar und konkurriert nicht mehr mit dem Fragebogen.
- Der Worker kennt den Kickoff als reine Serverseite; Clients aller Versionen senden weiter `message`, nur neue Clients dürfen zusätzlich `kickoff` setzen.
- Die Einführung bleibt über „Einführung erneut ansehen“ in den Einstellungen abspielbar; der Coach-Weg ist auch dort wählbar.
