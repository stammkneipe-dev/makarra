# Design-Tokens „Makarra"

Kompakte Tabellen zu [plan.md](plan.md), Abschnitt 3. Bei Widerspruch gilt plan.md. Namen sind die Asset-Catalog- und Swift-Bezeichner.

## Farben

Hell ist warmes Papier, dunkel ist Kreide auf Eisen. Akzente (`kraft`, `rad`) nur für Flächen ab 17 pt fett, Grafiken und Badge-Flächen, nie für Text darunter. Kleiner Text in Akzentfarbe nimmt die `…Ink`-Variante.

| Token             | Hell      | Dunkel    | Verwendung                               |
| ----------------- | --------- | --------- | ---------------------------------------- |
| `paper`           | `#F4EFE6` | `#121212` | Screen-Hintergrund                       |
| `surface`         | `#FBF8F2` | `#1C1C1C` | Karten, Sheets, Listenzeilen             |
| `ink`             | `#1F1B16` | `#EDEAE4` | Text, Kennzahlen                         |
| `inkSecondary`    | `#5E574D` | `#A8A39B` | Untertitel, Ziellinie im Chart           |
| `inkTertiary`     | `#706859` | `#8A847B` | Achsenbeschriftung, Metadaten            |
| `hairline`        | `#DDD5C8` | `#2E2E2E` | 1-pt-Kartenrand, Ring-Track              |
| `kraft`           | `#D9481C` | `#FF6A3D` | Kraft: Ring, Balken, Punkte, Symbole     |
| `kraftInk`        | `#B03A17` | `#FF6A3D` | Oranger Text, Badge-Text, App-Tint       |
| `kraftSoft`       | `#F7DDD2` | `#3A1E14` | Vorschlagszeile, `KRAFT`-Badge-Fläche    |
| `rad`             | `#4E7D1A` | `#C6F03C` | Rad: Chip, Wochenpunkte, Kennzahlen      |
| `radInk`          | `#2F520C` | `#D2F75A` | Grüner Text, Badge-Text, Cardio-Tint     |
| `radSoft`         | `#E1EDCF` | `#1F260C` | `RAD`-Badge-Fläche                       |
| `radFill`         | `#4E7D1A` | `#2F4D24` | Rad-Button mit weißer Schrift            |
| `kraftFill`       | `#C4411A` | `#C4411A` | Kraft-Button mit weißer Schrift          |
| `kraftFillStrong` | `#933012` | `#FF6A3D` | Einführungs-Button mit `paper`-Schrift   |
| `wasser`          | `#0B6F6E` | `#4FD8D0` | Schwimmen: Kennzahlen, Badge-Text        |
| `wasserSoft`      | `#D3EDEA` | `#12302E` | `SCHWIMMEN`-Badge-Fläche                 |
| `wasserFill`      | `#0B6F6E` | `#1D4F4C` | Schwimmen-Button mit weißer Schrift      |
| `stahl`           | `#35698F` | `#7FB2D9` | Gewicht: Trendlinie, Area, letzter Punkt |
| `stahlSoft`       | `#D8E5EF` | `#18283A` | Delta-Chips auf der Gewicht-Seite        |
| `danger`          | `#B3261E` | `#FF6B60` | Konto löschen, Feldfehler aus `issues`   |

`rad` ist dunkel ein helles Grün für Text, Kennzahlen und Linien auf `surface`. Weiße Schrift darauf hätte nur 1,3:1. Deshalb füllt `radFill` den `glassProminent`-Button „Neue Fahrt“: Weiß darauf hat hell 4,9:1 und dunkel 9,5:1 (WCAG AA ab 4,5:1). Dunkel hebt sich `radFill` mit 1,8:1 gegen `surface` und 2,0:1 gegen `paper` vom Hintergrund ab. Die Einführungs-Buttons („Mit KI-Coach planen“, „Selbst planen“, „Weiter“) nehmen `paper` auf `kraftFillStrong` (hell 6,9:1, dunkel 6,6:1); der Hardware-Kontrast-Audit besteht weiß auf `kraftFill` (5,1:1) nicht zuverlässig. `kraftFill` füllt die orangen `glassProminent`-Buttons („Training starten“, „Training beenden“, „Training planen“, „Anmelden“, Teilen): Weiß darauf hat 5,1:1, `kraft` selbst hätte hell 4,3:1 und dunkel 2,9:1. `kraft` bleibt für Ringe, Balken, Symbole und Text ab 17 pt fett oder 24 pt (3:1 reicht dort). `wasserFill` folgt derselben Regel: Weiß darauf hat hell 6,0:1 und dunkel 9,2:1. `ProjectTests` prüft das Weiß-Verhältnis aus dem Asset-Katalog.

Kleiner Text braucht 4,5:1 auf `paper` und `surface` (#238). `kraft` hat hell nur 3,7:1 auf `paper` und 4,0:1 auf `surface`, `rad` 4,3:1 auf `paper`. Deshalb gibt es `kraftInk` (hell 5,3:1 auf `paper`, 5,7:1 auf `surface`, 4,7:1 auf `kraftSoft`) und `radInk` (7,9:1, 8,5:1, 7,4:1 auf `radSoft`); dunkel sind `kraftInk` und `radInk` etwas heller als `kraft` und `rad`, die dort schon reichen. `kraftInk` ist die App-Tint, färbt also jede Button- und Link-Beschriftung. `inkTertiary` hat hell 4,8:1 auf `paper` und 5,2:1 auf `surface`, dunkel 5,1:1 und 4,6:1, und bleibt sichtbar heller als `inkSecondary`. `ProjectTests` prüft jedes Text-Token gegen `paper` und `surface` in beiden Modi. Systemfarben (`Section`-Überschriften, `ContentUnavailableView`, `role: .destructive`) bleiben bewusst Systemfarben, auch wo sie auf `paper` unter 4,5:1 liegen; wer mehr Kontrast braucht, schaltet in iOS „Kontrast erhöhen“ ein.

Die Area unter der Gewichtslinie verläuft von `stahl` mit 35 % Deckkraft nach transparent.

## Typografie

SF Pro Text für Text, SF Pro Rounded mit `.monospacedDigit()` für jede Kennzahl. Größen in pt, Dynamic Type über die genannte Basisrolle.

| Rolle         | Größe | Gewicht  | Schrift | Dynamic-Type-Basis | Beispiel                         |
| ------------- | ----- | -------- | ------- | ------------------ | -------------------------------- |
| `display`     | 40    | bold     | Rounded | `.largeTitle`      | „2/3" im Wochenring, „84,2 kg"   |
| `title`       | 28    | bold     | Text    | `.title`           | Screen-Titel „Kraft"             |
| `sectionHead` | 20    | semibold | Text    | `.title3`          | „Progression"                    |
| `metric`      | 28    | semibold | Rounded | `.title`           | Fahrten und Minuten der Woche    |
| `body`        | 17    | regular  | Text    | `.body`            | Token-Name, Wiegewert            |
| `callout`     | 16    | regular  | Text    | `.callout`         | Vorschlagszeile                  |
| `subhead`     | 15    | regular  | Text    | `.subheadline`     | „Kraft diese Woche", Übungszeile |
| `footnote`    | 13    | medium   | Text    | `.footnote`        | Badges, Datum in Listen          |
| `caption`     | 12    | regular  | Text    | `.caption`         | Achsen, „angelegt am"            |

## Raster, Radien, Größen

| Token            | Wert | Verwendung                           |
| ---------------- | ---- | ------------------------------------ |
| `space.unit`     | 4    | Grundraster, alle Abstände Vielfache |
| `space.row`      | 8    | Zeilen-Innenabstand                  |
| `space.cardGap`  | 12   | Abstand zwischen Karten              |
| `space.cardPad`  | 16   | Karten-Innenpolster                  |
| `space.edge`     | 20   | Screen-Rand                          |
| `space.section`  | 24   | Abstand zwischen Abschnitten         |
| `radius.card`    | 16   | Karten, Sheets                       |
| `radius.control` | 12   | Vorschlagszeile, Buttons, Felder     |
| `radius.chip`    | 8    | Badges, Chips                        |
| `radius.bar`     | 3    | Chart-Balken oben                    |
| `stroke.card`    | 1    | `hairline`-Rand, kein Schatten       |
| `ring.size`      | 120  | Wochenring Außenmaß                  |
| `ring.track`     | 10   | Ring-Strichstärke                    |
| `chart.weeks`    | 120  | Höhe „Letzte 8 Wochen"               |
| `chart.progress` | 140  | Höhe Progressionskarte               |
| `point.marker`   | 8    | Hervorgehobener Chart-Punkt          |
| `point.ride`     | 4    | Rad-Wochenpunkt, höchstens 3         |
| `line.trend`     | 2    | Gewichtslinie                        |

## SF Symbols

| Ort                      | Symbol                      | Aktiv / Variante             |
| ------------------------ | --------------------------- | ---------------------------- |
| Tab Kraft                | `dumbbell`                  | `dumbbell.fill`              |
| Tab Tracking             | `chart.line.uptrend.xyaxis` | —                            |
| Tracker Rad              | `bicycle`                   | —                            |
| Tracker Gewicht          | `scalemass`                 | —                            |
| Tracker Schwimmen        | `figure.pool.swim`          | —                            |
| Tab Verlauf              | `list.bullet.rectangle`     | `list.bullet.rectangle.fill` |
| Tab Einstellungen        | `gearshape`                 | `gearshape.fill`             |
| Rad-Chip, Neue Fahrt     | `bicycle.fill`              | —                            |
| Wiegen                   | `scalemass.fill`            | —                            |
| Vorschlag `add_weight`   | `arrow.up.right`            | —                            |
| Vorschlag `add_reps`     | `arrow.up`                  | —                            |
| Vorschlag `repeat`       | `arrow.uturn.backward`      | —                            |
| Vorschlag `no_history`   | `sparkles`                  | —                            |
| Token widerrufen (Swipe) | `xmark.circle`              | —                            |
| Konto löschen            | `trash`                     | Tönung `danger`              |

## Bewegung und Haptik

| Ereignis                         | Animation                                         | Haptik      |
| -------------------------------- | ------------------------------------------------- | ----------- |
| Standard-Übergänge               | `.spring(response: 0.35, dampingFraction: 0.85)`  | —           |
| Wochenring erscheint             | Füllung 0 → Wert, 0,6 s `easeOut`                 | —           |
| Balken „Letzte 8 Wochen"         | wachsen auf, 0,4 s, 0,03 s Versatz pro Balken     | —           |
| Zahlenwechsel                    | `.contentTransition(.numericText())`              | —           |
| Session oder Wiegung gespeichert | Sheet schließt, Refresh                           | `.success`  |
| Antwort 401                      | Wechsel zum Token-Screen                          | `.warning`  |
| Reduce Motion aktiv              | alle Animationen durch Überblenden 0,2 s ersetzen | unverändert |

Keine Parallaxe, keine Weichzeichner, keine Schatten, keine Verläufe außer der Gewichts-Area.
