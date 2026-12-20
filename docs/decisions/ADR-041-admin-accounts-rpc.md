# ADR-041: Kontenliste für Admins per RPC

Status: angenommen, 20.12.2026.

## Kontext

Henry will unter `billing.stammkneipe.dev/admin` sehen, welche Konten es gibt. Die Konten liegen in der D1-Datenbank von Makarra, die Admin-Seite gehört zu `stammkneipe-billing`.

## Entscheidung

- Makarra exportiert den Einstiegspunkt `MakarraAdmin` mit genau einer Methode `accounts()`. Sie liefert pro Konto nur Anlegedatum, E-Mail und Anzeigename, neueste zuerst, höchstens 500.
- Billing ruft ihn über die Service-Binding-Verbindung `MAKARRA` mit `entrypoint: "MakarraAdmin"` auf. Es gibt keine öffentliche Route. Billing prüft `Role:admin` in Keto, bevor die Seite die Liste lädt, wie bei allen anderen Admin-Seiten.
- Trainings, Körperdaten, Coach-Daten und IDs bleiben außen vor.
- `.dependency-cruiser.cjs` kennt `cloudflare:workers` als eingebautes Modul. Die Regel `not-to-unresolvable` gilt sonst unverändert; das Modul stellt die Runtime, wie Node seine eingebauten Module.

## Folgen

Jeder Worker mit einer Binding auf `MakarraAdmin` kann die E-Mails lesen. Neue Bindings brauchen deshalb einen eigenen ADR.
