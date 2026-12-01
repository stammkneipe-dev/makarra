# ADR-004 App-Login über Cloudflare Access statt eingefügtem Token

## Kontext

Bis zum 01.12.2026 hat sich die App mit einem API-Token angemeldet (`docs/ios/plan.md`, Abschnitt 2, Variante b). Henry meldet sich dafür im Browser an, legt einen Token an und fügt ihn in die App ein. Alderra und Fennra melden sich direkt in der App über Cloudflare Access an. Henry will das auch für Makarra. API-Tokens sollen nur noch für API-Zugriffe von außen gelten, etwa für den Coach-Agenten.

## Entscheidung

- **Die App startet den bestehenden OIDC-Flow** mit `GET /auth/oidc/access/start?client=ios` in `ASWebAuthenticationSession`. `login_transactions.client` merkt sich, wer den Login gestartet hat.
- **Der Callback setzt für `ios` kein Cookie.** Er speichert einen einmaligen Übergabecode als SHA-256 in `login_handoffs` (60 Sekunden gültig) und leitet nach `makarra://auth/finish?code=…` um. Der Browser-Login bleibt unverändert.
- **`POST /auth/app/exchange`** löst den Code genau einmal gegen einen API-Token ein. Der Token bekommt `api_tokens.source = 'app'` und als Namen den Gerätenamen. Er steht in derselben Token-Liste und lässt sich dort wie jeder andere widerrufen.
- **Die App nutzt danach denselben Bearer-Pfad wie bisher.** Ein eigener Sitzungstyp für Apps ist nicht nötig. Es bleibt ein Auth-Mechanismus pro Richtung: Cookie für den Browser, Bearer für alles andere.
- **Token einfügen bleibt als Rückfall** im Anmeldebildschirm, eingeklappt unter „Mit API-Token anmelden".
- **Der Rückkanal hängt am eigenen URL-Schema `makarra`.** Ein anderer Prozess könnte das Schema registrieren. Der Code taugt dann aber nichts ohne die Browser-Sitzung: Er ist einmalig, nach 60 Sekunden ungültig und nur über den Callback mit dem `ft_oidc`-Cookie desselben Browsers zu bekommen.

## Abgelehnt

- **Universal Link statt eigenem Schema:** sicherer gegen fremde Schema-Registrierungen. Er braucht aber Associated Domains im Profil und eine `apple-app-site-association` auf dem Worker. Das lohnt sich, wenn die App öffentlich wird. Den Wechsel hält Folgearbeit fest.
- **Eigene App-Sessions mit Ablaufzeit statt API-Tokens:** zweiter Bearer-Typ und zweite Prüfung im Worker. Ein widerrufbarer Token mit Gerätenamen erfüllt denselben Zweck.

## Folgen

- Migration `0006_app_login.sql`: `login_transactions.client`, Tabelle `login_handoffs`, `api_tokens.source`.
- Die Access-App „Makarra OIDC" braucht keine Änderung, denn die Redirect-URI bleibt `https://makarra.stammkneipe.dev/auth/oidc/access/callback`.
- `openapi.json` dokumentiert `client` am Start-Endpunkt und `/auth/app/exchange`.
