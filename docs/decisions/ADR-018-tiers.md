# ADR-018 Stufen und signierter Nachweis

## Kontext

Issue #103: Fundament für die Stufen Plus, Premium und VIP, noch ohne Verkauf. Die Stufen gelten für alle stammkneipe-Apps. Quelle der Wahrheit ist das D1 von `stammkneipe-billing`; Keto spiegelt sie nur. Später kommen App Store, Stripe und Google Play als Quellen dazu. Die erste Funktion ist das Overlay „Gold“ im Teilen-Dialog der iOS-App. Manipulation soll so schwer wie möglich sein.

## Entscheidung

- **Stufen** `none < plus < premium < vip`; jede höhere enthält die niedrigeren (`src/domain/tiers.ts`).
- **Billing per Service Binding** `BILLING` → `stammkneipe-billing`, Entrypoint `Billing`, RPC `entitlement(oryId, "makarra")`. Kein öffentlicher Endpunkt, kein Geheimnis in Makarra. Die Antwort wird mit Zod gelesen; Fehler oder Vertragsbruch sind 503.
- **Ory-ID** ist das `subject` der `auth_identities`-Zeile mit dem Issuer `OIDC_ORY_ISSUER` (ADR-015). Wer sich nie über Ory angemeldet hat, bekommt `{tier: "none"}` ohne Billing-Aufruf und ohne Nachweis.
- **`GET /api/entitlement`** reicht `tier`, `proof` und `expires_at` durch, dazu `ory_id`, damit die App `sub` gegen die eigene Ory-ID prüfen kann. `Cache-Control: private, no-store`.
- **Nachweis** ist eine kompakte JWS (ES256) von Billing mit `iss`, `sub` (Ory-ID), `aud` (`makarra`), `tier`, `iat`, `exp` (24 h). Die App prüft Signatur, `sub`, `aud` und `exp` mit einem eingebauten öffentlichen Schlüssel.
- **`GET /api/entitlement/assets/gold`** fragt Billing selbst erneut und streamt `makarra/gold/pack.json` aus dem privaten Bucket `stammkneipe-premium-assets` nur ab Plus. Ein mitgeschickter Nachweis zählt nicht. Sonst 403 mit dem neuen Fehlercode `forbidden`.
- **Kein lokales Flag.** Weder Worker noch App speichern „ist Plus“. Die App hält den Nachweis höchstens bis `exp` und lädt das Paket in den Cache-Ordner, den sie beim Ablauf leert.

## Abgelehnt

- **Flag in Makarras D1 oder in UserDefaults:** zweiter Besitzer desselben Fakts, und ein Flag auf dem Gerät lässt sich setzen. Der Nachweis lässt sich ohne den privaten Schlüssel nicht fälschen.
- **Keto in Makarra abfragen:** Keto ist nur Spiegel und läuft per Cron hinterher.
- **Öffentlicher Billing-Endpunkt mit Nutzer-Token:** Billing müsste Makarras Tokens prüfen; das Binding braucht nichts davon.
- **Schrift im App-Bundle:** jeder könnte sie aus dem IPA ziehen.

## Folgen

- Fehlercode `forbidden` kommt hinzu. Alte Apps rufen die neuen Routen nie auf; die neue App kennt den Code.
- Der öffentliche Schlüssel aus Billings JWKS steht in `ios/Makarra/Services/EntitlementKey.swift`; ein Test prüft ihn gegen den `kid` (RFC 7638). Ein neuer Billing-Schlüssel braucht einen neuen App-Build.
- Das Gold-Video (8 s, 1080×1920, H.264) entsteht auf dem Gerät und liegt nur in `tmp`, bis der Editor schließt.
- Der Bucket `stammkneipe-premium-assets` und der Billing-Worker müssen vor dem Deploy existieren, sonst schlägt `wrangler deploy` fehl.
