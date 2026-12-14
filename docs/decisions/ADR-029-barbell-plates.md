# ADR-029 Hantelscheiben pro Seite

## Kontext

Bei Langhantelübungen muss der Nutzer selbst ausrechnen, welche Scheiben pro Seite auf die Stange kommen (#275). Die Scheibenbestände unterscheiden sich je nach Gym: Henrys Gym hat keine 15- und 25-kg-Scheiben. Die Einstellung (Stangengewicht, vorhandene Scheiben) muss pro Konto server-seitig liegen, damit iOS und Android dieselbe Anzeige zeigen, und offline verfügbar sein (die zuletzt geladene Einstellung genügt).

Katalogzeilen haben `equipment = NULL` (ADR-013); nur eigene Übungen tragen ein Gerät. Einträge in Sitzungen und Plänen führen deshalb neu `exercise_equipment` mit (wie `exercise_measure`, ADR-016). Die Anzeige erscheint in v1 für Übungen mit `equipment = "barbell"`; eine Ableitung für den Katalog ist ein Folge-Schritt, keine Datenmigration jetzt.

## Entscheidung

**Reine Domänenfunktion.** `src/domain/plates.ts`: `platesPerSide(targetKg, barKg, enabledPlates)` liefert einen diskriminierten Typ:

```ts
type PlatesPerSide =
  | { kind: "exact"; perSide: number[] }
  | { kind: "nearest"; perSide: number[]; loadKg: number; deltaKg: number }
  | { kind: "belowBar" }
  | { kind: "noPlates" };
```

Pro Seite wird gierig von groß nach klein mit unbegrenzter Stückzahl zusammengesetzt; Einheiten sind ganze Gramm, damit 0,1-kg-Schritte nicht driften. Erreichbar heißt: Rest 0 nach der gierigen Komposition. Sonst ist `nearest` die gierige Ladung oder — wenn eine kleinste Scheibe mehr bringt als sie kostet — diese Ladung plus einer kleinsten Scheibe; Gleichstand bleibt unter dem Ziel. `deltaKg` ist vorzeichenbehaftet (erreichbare Ladung minus Ziel). Ziel gleich Stange ist `exact` mit leerer Liste, auch ohne aktivierte Scheiben; Ziel unter der Stange ist `belowBar`; keine Scheibe aktiviert und Ziel über der Stange ist `noPlates`. Unbekannte oder doppelte Eingaben werden ignoriert; nur die sieben Nenner 25/20/15/10/5/2.5/1.25 gelten.

**Eine Quelle der Wahrheit per Testvektoren.** iOS (Swift) und Android (Kotlin) portieren denselben Algorithmus 1:1. `data/plates-vectors.json` ist das gemeinsame Fixture, das TS-, Swift- und Kotlin-Tests lesen; ein Definitionsfehler fällt auf allen drei Plattformen auf. Die Alternative (Berechnung per API) verworfen: die Anzeige muss offline im Live-Training laufen und wäre bei jedem Gewichtsschritt ein Request.

**Speicherung.** Migration `0028` fügt den `profiles`-Zeilen hinzu: `bar_weight_kg REAL NOT NULL DEFAULT 20` und `enabled_plates_kg TEXT NOT NULL DEFAULT '[25,20,15,10,5,2.5,1.25]'` (JSON-Liste, kanonisch absteigend dedupliziert) sowie `plate_colors TEXT NOT NULL DEFAULT '{}'`. `GET/PATCH /api/profile` lesen und schreiben alle Felder; Zod prüft an der Grenze: Stange 0–50 kg in 0,5er-Schritten, Scheiben nur die sieben Nenner (leer erlaubt). Kein MCP (Auftrag #275). Alte Apps ignorieren die neuen Felder (AGENTS.md Regel 6: nur hinzufügen).

**Farben.** Die Scheibenfarbe ist pro Nenner aus einer festen Palette wählbar (kein freier Picker): `red, blue, yellow, green, white, black, silver, orange, purple`. Gespeichert sind nur Overrides als JSON-Objekt (`{"25":"blue","2.5":"black"}`); fehlende Einträge bedeuten die Standardfarbe (IWF/IPF: 25 rot, 20 blau, 15 gelb, 10 grün, 5 weiß, 2,5 rot klein, 1,25 silber). Dieselben Farb-Tokens (hell/dunkel, 1-px-Umriss je Scheibe) gibt es in beiden Apps. Unbekannte Schlüssel oder Denominatoren werden serverseitig und in den Apps still auf die Standardfarbe zurückgeführt — ein neuer Client kann eine Farbe schicken (z. B. `pink`), die ein alter Server verwirft, ohne zu brechen. In den Einstellungen stellt jede Scheibenreihe (Toggle + Farbwahl mit Namen wie „Rot") die Farbe ein, eine Vorschau der Stange zeigt die aktuellen Farben, und „Standardfarben" löscht nur die Overrides, nicht die aktivierten Scheiben.

**Anzeige.** Live-Training (Arbeits- und Aufwärmsätze, ADR-009) und der Satz-Adjuster beim Gewichteditieren zeigen die Scheiben pro Seite grafisch (eine Seite der Stange: Hülse, dann Scheiben von innen nach außen, größte zuerst, Höhe nach Nenner) und daneben als kleine Sekundärzeile ohne Einheit, z. B. „20 · 10 · 2,5"; die Grafik ist für VoiceOver/TalkBack verborgen, nie farballeinig; erledigte Sätze zeigen nichts. `nearest` steht als „≈ 20 · 10 (−0,5 kg)", `belowBar` als „nur Stange" (nur Hülse gezeichnet), `noPlates` zeigt nichts. VoiceOver/TalkBack spricht „pro Seite 20, 10 und 2,5 Kilogramm". Verlauf, Plan-Editor und Statistik zeigen in v1 nichts. Die Apps cachen die zuletzt geladene Profileinstellung und rechnen offline mit ihr.

## Abgelehnt

- Berechnung auf dem Server pro Satz: extra Roundtrips, offline unmöglich.
- Optimale Münzwechsel-Suche statt Gierig-plus-Kleinste: für die kanonischen Nenner nicht nötig, schwerer in drei Sprachen deckungsgleich zu halten; `nearest` ist bewusst die gierige Näherung (siehe oben).
- Scheiben als sieben Boolean-Spalten: eine JSON-Liste bleibt eine Spalte und ein Patch-Feld.
- Langhantel aus dem Slug ableiten (`barbell-*`): Slug-Prefixe sind kein Vertrag; `equipment` ist der Vertrag (ADR-013).

## Folgen

`mise run check` bleibt grün; alte App-Versionen lesen das Profil unverändert. Deploy braucht Migration `0028` vor dem Worker (Repo-Ablauf). Die Katalog-Lücke (`equipment` nur bei eigenen Übungen) bleibt sichtbar und ist als Folge-Issue zu entscheiden, nicht in diesem PR.
