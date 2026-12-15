# ADR-034 Rechner neben e1RM

## Kontext

Issue #290: neben dem geschätzten 1RM sollen kleine Rechner stehen: Wilks/DOTS, FFMI, Körperfett und BMI. Das Profil kennt nur Größe und letztes Gewicht; Alter und Geschlecht gibt es nicht. Die Formeln müssen in drei Sprachen (TS, Swift, Kotlin) deckungsgleich sein, sonst zeigen iOS und Android bei gleicher Eingabe verschiedene Zahlen.

## Entscheidung

**Reine Funktionen bei den e1RM-Helfern.** Die Rechner liegen in `src/domain/one-rep-max.ts` neben Epley. Ein eigenes Modul in `src/domain` wäre aus der Workersicht eine Waise (kein Produktionspfad braucht die Rechner), und `no-orphans` verbietet das. Ein Server-Endpunkt nur zur Rechtfertigung des Moduls wäre falsch.

**Formeln und Quellen.**
- BMI: `Gewicht kg / Größe m²` (WHO).
- Körperfett: Deurenberg, Weststrate & Seidell 1991: `1,2·BMI + 0,23·Alter − 10,8·Geschlecht − 5,4` (Geschlecht 1 männlich, 0 weiblich), geklemmt auf 2–60 %.
- FFMI: Kouri et al. 1995: fettfreie Masse / Größe m², normalisiert auf 1,80 m mit `+ 6,1·(1,8 − Größe m)`. Für beide Geschlechter 6,1; manche Rechner nehmen 6,3 für Frauen, aber eine Formel ist besser prüfbar.
- Wilks: Original von 1994, Skala 500, Polynom fünften Grades. Das Körpergewicht wird auf den veröffentlichten Bereich geklemmt (Männer 40–201,9 kg, Frauen 26,51–154,53 kg), wie bei OpenPowerlifting.
- DOTS: Konertz/BVDK 2019, Skala 500, Polynom vierten Grades, Körpergewicht geklemmt (Männer 40–210 kg, Frauen 40–150 kg).

**Eine Quelle der Wahrheit per Testvektoren.** `data/calculators-vectors.json` ist das gemeinsame Fixture für die TS-, Swift- und Kotlin-Tests. Die Polynome laufen überall in derselben Horner-Reihenfolge, jeder Wert wird am Ende auf zwei Dezimalen gerundet.

**Keine REST-Erweiterung.** Die Rechner sind reine Client-Mathematik und laufen offline; kein OpenAPI-Change, keine Migration.

**Eingaben.** Gewicht 30–300 kg, Größe 100–250 cm, Alter 14–100 Jahre, Leistung 1–600 kg, Geschlecht männlich/weiblich. Die UI zeigt Alter und Geschlecht lokal, Größe und Gewicht bleiben freie Felder, die Leistung ist mit dem besten e1RM vorbelegt.

**UI.** Ein kompakter „Rechner“-Block in der Kraft-Statistik unter der Progressionsliste (dort steht das e1RM), auf iOS und Android im selben Kartenstil. Strings de/en/es/pt.

## Abgelehnt

- US-Navy-Umfang statt Deurenberg: Maßband-Eingaben (Taille, Hals, Hüfte) statt eines Altersfelds, mehr Validierung, mehr Fehlerquellen.
- 6,3 für Frauen beim FFMI: zweite Formel ohne eindeutige Quelle, erschwert die Vektoren.
- Wilks 2020: DOTS bildet die moderne Skala ab; Wilks bleibt die klassische Vergleichszahl.
- Rechnung auf dem Server: Roundtrip, offline unmöglich.
- Alter und Geschlecht im Profil speichern: API- und Migrationsänderung für eine reine Anzeige.

## Folgen

Keine Migration, kein API-Change. Die Rechner hängen an denselben Vektoren wie die Hantelscheiben; eine falsche Portierung fällt auf allen drei Plattformen auf.
