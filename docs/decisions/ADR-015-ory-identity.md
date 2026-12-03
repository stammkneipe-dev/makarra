# ADR-015 Ory-Login und einmalige Übernahme der Access-Konten

## Kontext

Der Login läuft über Cloudflare Access mit One-Time PIN per E-Mail (ADR-002, ADR-004). Henrys Freunde fanden das verwirrend. Ziel von #81 ist ein Konto für alle stammkneipe-Apps, Login mit Apple, Google oder Passkey und Daten mit anderen teilen. Der Ory-Stack (Kratos, Hydra, Keto, Talos, OSS v26.2.0) läuft im Repo `henrysachs/identity` auf `auth.stammkneipe.dev` (dort ADR-001).

In Produktion gibt es drei Nutzer, alle mit einer Access-Identität. Kratos OSS verknüpft importierte Identitäten nicht automatisch: `use_auto_link` und `account_linking_mode: automatic` wirken nur in Ory Network oder OEL. Ein Pre-Import in Kratos fällt damit weg.

## Entscheidung

- **Provider `ory`:** Hydra ist Issuer `https://auth.stammkneipe.dev`, vertraulicher Client `makarra-web` (`client_secret_basic`), PKCE, `REQUIRE_EMAIL_VERIFIED=true`, Redirect `https://makarra.stammkneipe.dev/auth/oidc/ory/callback`, Secret `OIDC_ORY_CLIENT_SECRET`. Die Konfiguration folgt dem Muster aus ADR-002. Neu ist nur der optionale Untertitel `OIDC_<ID>_HINT` auf `/login` („Apple, Google oder Passkey“).
- **Der E-Mail-Code-Login fällt weg.** Während der Migration gilt `OIDC_PROVIDERS="ory,access"`, danach nur `"ory"`. Dann bietet `/login` nur noch Ory an.
- **Einmalige Übernahme.** Solange `OIDC_LEGACY_LINK_ISSUER` gesetzt ist (der Access-Issuer), gilt für einen Login eines anderen Issuers ohne bekannte `(issuer, subject)`:
  1. `email_verified` muss `true` sein, sonst Abbruch ohne Konto.
  2. Genau ein Nutzer hat eine Access-Identität mit derselben E-Mail (ohne Groß- und Kleinschreibung) und noch keine Identität dieses Issuers: Makarra legt für diesen Nutzer eine neue Zeile in `auth_identities` an. Gleiche `user_id`, alle Daten bleiben.
  3. Mehrere Treffer oder ein schon übernommenes Konto: keine Verknüpfung, kein neues Konto. Eine deutsche Seite nennt die Support-Adresse.
  4. Kein Treffer: Rückfrage „Neues Konto anlegen oder anderen Anbieter wählen?“. Erst die Bestätigung legt ein Konto an. Die wartende Anmeldung liegt einmalig und 5 Minuten in `pending_signups`, nur als SHA-256 des Codes aus dem Cookie `ft_signup`. Das fängt Apples „E-Mail verbergen“ ab.

  Das ist eine bewusste, befristete Ausnahme von „E-Mail verknüpft nie“ (ADR-002): nur alte Access-Zeilen, deren Adresse per One-Time PIN bewiesen ist, nur verifizierte Adressen des neuen Providers, nur solange die Variable gesetzt ist. Ohne Variable gilt ADR-002 unverändert.

- **Alias für alte App-Builds:** `OIDC_PROVIDER_ALIASES="access=ory"`. Ist `access` nicht mehr konfiguriert, leitet `/auth/oidc/access/start` dauerhaft per 302 mit derselben Query (`client=ios` bleibt) auf `/auth/oidc/ory/start`. Solange `access` konfiguriert ist, wirkt der Alias nicht. 302 statt 301, damit ein Rollback nicht an gecachten Weiterleitungen hängt. Installierte Builds mit festem `providerID = "access"` melden sich so weiter an.
- **iOS** bleibt bei Handoff und `ft_` (ADR-004). Installierte Builds akzeptieren nur `ft_` mit 43 Zeichen.
- **`ft_`-Tokens bleiben dauerhaft** gültig (Demo-Zugang, Coach-Bots, App). Eine Abschaltung ist nicht geplant.
- **MCP:** `@cloudflare/workers-oauth-provider` bleibt Authorization Server (ADR-008). Der Login hinter `/oauth/authorize` läuft über den aktiven Provider. Ein Wechsel zu Hydra folgt erst, wenn Hydra OSS RFC 8707 kann.
- **Spätere Schritte von #81**, nicht Teil dieser Umsetzung: persönliche API-Keys über Talos (`stk_v1_…`, 1 Jahr gültig, Warnung 30 Tage vorher) mit D1-Cache (10 Minuten frisch, bei Ausfall 24 Stunden, unbekannte Keys bei Ausfall `503`). Freigaben über Keto (`MakarraTrainingLog` und `MakarraBodyweight` getrennt, Relation `viewers`, Einladungslink 7 Tage). Der Worker erreicht Talos und Keto über `gate.auth.stammkneipe.dev` mit mTLS und Header-Secret.
- **Tests:** Ein ausgehender Test-Router (`test/outbound.ts`) verteilt alle Fetches nach Host an den lokalen OIDC-Provider. Der Provider nimmt den Issuer aus dem Origin. Darum laufen Access (`:8789`) und Ory (`:8790`) als zwei Issuer im selben Lauf. Kein `vi.mock`.

## Abgelehnt

- **Pre-Import in Kratos:** OSS hat kein `use_auto_link`, der erste Google-Login würde mit „Konto existiert“ blockieren.
- **Neues Konto ohne Rückfrage während der Migration:** Wer bei Apple „E-Mail verbergen“ wählt, bekäme still ein leeres Zweitkonto.
- **Übernahme ohne `email_verified` oder auf beliebige Issuer:** öffnet die Übernahme fremder Konten über eine unbewiesene Adresse.
- **Alias als 301:** Browser cachen ihn, ein Rollback auf `access` bräche.
- **Hydra-Tokens für iOS jetzt:** Alte Builds kennen nur `ft_`, Refresh fehlt in App, Widgets und Watch.
- **Hydra als MCP-Authorization-Server jetzt:** kein RFC 8707 und kein CIMD in OSS. Alle Verbindungen müssten neu angelegt werden.
- Hydra `client_credentials` als persönliche Keys, Talos-Derived-JWTs für Bots, Cloudflare Tunnel, Freigabe pro Workout, Einladung per E-Mail. Begründungen stehen im Plan in #81.

## Folgen

- Keine neue Abhängigkeit.
- Migration `0016_pending_signups.sql`. Die Tabellen für Talos und Keto (`talos_key_cache`, `share_invitations`) bekommen die nächste freie Nummer, `0017`.
- Neue Vars `OIDC_ORY_*`, `OIDC_LEGACY_LINK_ISSUER` und `OIDC_PROVIDER_ALIASES`. Neues Secret `OIDC_ORY_CLIENT_SECRET`.
- `wrangler.jsonc` bleibt bei `OIDC_PROVIDERS="access"`, bis Hydra läuft. Sonst bräche jeder Deploy den Login, weil das Ory-Secret fehlt. Der Deploy mit Ory setzt `"ory,access"` und nimmt `OIDC_ORY_CLIENT_SECRET` in `secrets.required` auf.
- Ablauf: Henry meldet sich zuerst über Ory an, dann die zwei Freunde. Haben alle drei eine Ory-Identität: `OIDC_PROVIDERS="ory"`, `OIDC_LEGACY_LINK_ISSUER` und der Übernahme-Code fliegen raus, Secret `OIDC_ACCESS_CLIENT_SECRET` löschen, Henry löscht die Access-App „Makarra OIDC“. Der Alias bleibt. Die alten `auth_identities`-Zeilen bleiben als Historie. Rollback bis dahin: `OIDC_PROVIDERS="access"`.
- Fällt der VPS aus, gibt es keine neuen Logins. Bestehende Sessions (30 Tage), App- und Bot-Tokens laufen weiter.
