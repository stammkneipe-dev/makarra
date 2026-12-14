# ADR-002 Multi-User, OIDC-Login und API-Tokens pro Nutzer

## Kontext

Henry hat am 30.11.2026 den Umfang geändert. Der bisherige Vertrag war ein Ein-Nutzer-Log: ein globales `API_TOKEN` für den Bot, `DASHBOARD_PASSWORD` für den Browser. Gewünscht ist jetzt: mehrere Benutzer, die sich per OIDC anmelden (mehrere Provider, so wie [voltonaut](https://github.com/henrysachs/voltonaut) es mit ADR-013 und ADR-026 gelöst hat), und pro Nutzer anlegbare API-Tokens für den eigenen Agenten.

Voltonaut hat das Muster produktionserprobt: konfigurierte Provider-Liste, Authorization Code + PKCE S256, Login-Transaktionen in der Datenbank, opake Bearer-Sessions, nur SHA-256-Hashes gespeichert, Identität ist `(issuer, subject)`, E-Mail nur Kontaktattribut. Dessen Server läuft als NestJS auf einem VPS; hier läuft alles in einem Cloudflare Worker mit D1.

## Entscheidung

- **Multi-User.** `users`, `auth_identities`, `profiles`; alle Trainingsdaten hängen an `user_id`. Was einem anderen Nutzer gehört, ist `404`.
- **OIDC-Login** mit `openid-client` 6.9.0 (gleiche Major wie im Voltonaut, neue Zeile in `docs/dependencies.md`). Login-Transaktionen (state, nonce, PKCE-Verifier, 5 Minuten, einmalig) liegen in D1. Weil das Dashboard vom selben Worker und derselben Origin ausgeliefert wird, entfällt der SPA-Handoff aus dem Voltonaut: der Callback setzt die Session-Cookie direkt.
- **Erster Provider ist eine neue Cloudflare-Access-OIDC-App** im selben Account, getrennt vom Voltonaut-Pilot. Redirect-URI exakt `https://makarra.stammkneipe.dev/auth/oidc/access/callback`. Offene Registrierung mit verifizierter E-Mail; wer überhaupt rein darf, regelt die Access-Policy. Weitere Provider sind später nur Env-Konfiguration, wie im Voltonaut (ADR-026 dort).
- **Domain:** `makarra.stammkneipe.dev`, Custom Domain auf dem Worker (Zone `stammkneipe.dev`).
- **API-Tokens pro Nutzer:** `ft_` + 32 Zufallsbytes base64url, wird genau einmal angezeigt, in D1 nur der SHA-256-Hash; anlegen und widerrufen über Dashboard-Formulare und über `/api/tokens`.
- **Entfallen:** `DASHBOARD_PASSWORD`, globales `API_TOKEN`, Passwortformular. Tests fahren den echten OIDC-Flow gegen einen lokalen signierenden Testprovider (wie E5-06 im Voltonaut), kein `vi.mock`.
- **Globaler Übungskatalog** aus [yuhonas/free-exercise-db](https://github.com/yuhonas/free-exercise-db) (Public Domain), gepinnt auf den Head-Commit `fe40028def68793fbd5c652402420a4c63d28a1e` von PR #26 (Fork `vikaskoppineedi`, Branch `add-videourl-to-source-files`), weil Upstream den PR noch nicht gemergt hat. Das Seed-Skript liest den Commit aus unserem Fork `stammkneipe-dev/free-exercise-db` (Tag `makarra-seed-fe40028d`), damit der Stand erhalten bleibt, falls der Fork des PR-Autors verschwindet. Der PR ergänzt YouTube-`videoUrl` pro Übung; wir speichern nur die Links. Englische Namen zunächst. Muskelgruppe `legs` ergänzt. `ergometer` bleibt handgesetzte `bike`-Zeile.

## Abgelehnt

- **Voltonaut-Pilot-App erweitern** (nur Redirect-URI ergänzen): spart Setup, koppelt aber die Registrierung beider Apps.
- **Voltonaut als direkter OAuth-Provider des Trackers** (voller Client-Flow gegen deren Server): maximaler Codeumfang und Abhängigkeit von einem anderen Dienst, gegen das Ziel „alles in einem Backend".
- **Passwort-Login behalten:** für Multi-User ohne Mailversand unbezahlbar unsauber; OIDC liefert die Identität gratis.
- **Nur Cloudflare Access vor den Worker schalten, ohne Worker-seitige Validierung:** auf `wrangler dev` und in Tests nicht fahrbar, und die App wäre dann nicht ohne Cloudflare testbar.

## Folgen

- `openid-client` ist eine neue Laufzeitbibliothek und steht in `docs/dependencies.md` (dieses ADR ist die Freigabe).
- `migrations/0001_init.sql` wird neu geschrieben; es existieren noch keine Datenbanken mit Daten.
- `wrangler.jsonc` verliert `ATHLETE_NAME`, `HEIGHT_CM`, `WEEKLY_STRENGTH_TARGET` (Profil wird pro Nutzer in D1 gespeichert) sowie `API_TOKEN`/`DASHBOARD_PASSWORD`; es gewinnt `OIDC_*`-Vars und die Custom Domain.
- `sessions` (Login) und `sessions_data` (Training) teilen sich den Namen nicht; nach außen heißen Trainings weiter `sessions`.
- Abgewogene Altlast: Login-Rate-Limiting über einmalige Transaktionen hinaus entfällt im Erstbau (`decisions.tsv` offen, wenn es blockt).
