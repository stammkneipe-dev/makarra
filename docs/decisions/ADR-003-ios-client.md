# ADR-003 iOS-Client in `ios/` mit eigenem Gate

## Kontext

Henry hat am 30.11.2026 entschieden: Die native App kommt, Mindestversion iOS 26, sie schreibt in v1 selbst (Sessions und Wiegungen). Plan und Design stehen in `docs/ios/plan.md` und `docs/ios/design-tokens.md`. Die App spricht nur `/api/*` mit einem per-user Bearer-Token (ADR-002). Ihre Swift-Modelle spiegeln `openapi.json`.

## Entscheidung

- **Der Client liegt in `ios/` dieses Repos.** So ändern sich `openapi.json` und die Swift-Modelle im selben Diff, und ein Review sieht beide Seiten des Vertrags.
- **Eigenes Gate: `ios/scripts/check.sh`.** Es erzeugt das Projekt mit XcodeGen aus `ios/project.yml`, baut und führt die Unit-Tests auf einem benannten Simulator aus. Es läuft getrennt von `mise run check`, weil `mise.toml` geschützt ist und weil der Worker-Check ohne Xcode laufen muss (CI ist `ubuntu-latest`).
- **Das `.xcodeproj` ist generiert** und steht in `ios/.gitignore`. Quelle ist `ios/project.yml`.
- **Keine Swift-Pakete von Dritten.** URLSession, SwiftUI, Swift Testing und Security reichen. `docs/dependencies.md` bleibt unverändert. Eine neue Swift-Abhängigkeit braucht wie im Worker einen ADR.
- **Kennungen** stehen in `docs/ios/plan.md`, Abschnitt „Kennungen". Im Code stehen sie genau einmal, in `ios/Shared/AppIdentifiers.swift`. `project.yml` wiederholt sie als Build-Settings für Info.plist und Entitlements, ein Test prüft, dass beide übereinstimmen.
- **Der sichtbare App-Name** steht nur in `project.yml` (`INFOPLIST_KEY_CFBundleDisplayName`). Code liest ihn zur Laufzeit aus dem Bundle.
- **Signierung:** Team `NFA76YYT27`, automatische Signierung, kein fest eingetragenes Profil und kein Zertifikatsname. Das Gate baut nur für den Simulator und braucht keine Signieridentität.

## Abgelehnt

- **Eigenes Repo für die App:** Vertragsänderungen bräuchten zwei abgestimmte PRs, und die Modelle würden unbemerkt veralten.
- **Gate in `mise.toml` einhängen:** ändert eine geschützte Datei und macht den Linux-CI-Lauf von Xcode abhängig.
- **Committetes `.xcodeproj`:** unlesbare Merge-Konflikte. XcodeGen erzeugt es reproduzierbar.
- **OpenAPI-Codegenerator für Swift:** wäre eine Abhängigkeit, und vier Aggregat-Schemas sind im Entwurf noch leere Objekte. Handgeschriebene Modelle mit Fixtures sind kleiner und lesbarer.

## Folgen

- Wer `openapi.json` ändert, passt im selben Diff `ios/Makarra/Models` und die Fixtures in `ios/MakarraTests/Fixtures.swift` an und lässt `ios/scripts/check.sh` laufen.
- `PersonalBest`, `Progression`, `WeeksResponse` und `TrendResponse` folgen bis Phase 4 `PLAN.md` und `src/types.ts`. Mit dem generierten `openapi.json` werden sie neu abgeglichen.
- CI führt das iOS-Gate noch nicht aus. Ein macOS-Job wäre eine Änderung an `.github/**` und braucht Henrys Freigabe.
