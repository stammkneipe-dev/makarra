# ADR-007 Foto mit Trainingswerten teilen

## Kontext

Henry will nach einem Krafttraining ein Foto mit den Werten des Trainings teilen, so wie bei Strava: in der Instagram-Story, in WhatsApp oder in Fotos. Die App hat dafür noch nichts.

## Entscheidung

- **Alles bleibt auf dem Gerät.** Die App lädt kein Foto hoch und speichert keins. Das Foto liegt nur im Speicher, solange der Editor offen ist. Das fertige Bild verlässt die App nur über das Teilen-Menü oder über „In Fotos sichern", und beides löst der Nutzer aus. Der Worker bleibt unverändert.
- **Einstiege:** „Foto teilen" im Menü eines Krafttrainings im Verlauf und als Knopf in der Zeile „Training gespeichert". Beide öffnen einen Editor im Vollbild.
- **Fotoquelle:** die Kamera über `UIImagePickerController` (SwiftUI hat unter iOS 26 keine eigene Kamera-Ansicht), die Mediathek über `PhotosPicker`, oder ein schlichter Hintergrund (Papier oder Dunkel). So lässt sich auch ohne Foto teilen.
- **Berechtigungen:** `NSCameraUsageDescription` für die Kamera und `NSPhotoLibraryAddUsageDescription` für „In Fotos sichern", nur Hinzufügen (`.addOnly`). `PhotosPicker` läuft außerhalb der App und braucht keinen Lesezugriff auf die Mediathek.
- **Stile, per Wischen:** Minimal (Datum, Dauer, Volumen, Sätze), Übungen (die drei Übungen mit dem meisten Volumen und ihr schwerster Satz), Bestleistung (nur wenn eine Übung einen neuen Rekord hat, sonst ausgeblendet), Woche (Mo bis So und „3/3 diese Woche"). Die Daten kommen aus den vorhandenen Endpunkten `GET /api/sessions` und `GET /api/exercises/{id}/history`.
- **Marke:** Eine Lockup aus Hantelscheibe und dem Wort „Makarra" sitzt in einer wählbaren Ecke. Die Scheibe gibt es flach in Weiß oder Schwarz, als SwiftUI-`Shape` mit Even-Odd-Füllung, und als graue Original-Scheibe aus dem getönten App-Icon (Asset `PlateMark`, transparent außen und im Loch). Die Textfarbe ist Weiß oder Schwarz. Liegt die Ecke am selben Rand wie die Werte, rücken die Werte nach innen.
- **Export:** `ImageRenderer` in fester Größe, 1080 × 1920 (9:16, Story) oder 1080 × 1350 (4:5, Feed), als PNG. Die Schrift im Bild hat feste Größen. Die Vorschau im Editor ist dasselbe Bild verkleinert.

## Abgelehnt

- **Fotos auf dem Server speichern:** Mehr Speicher, mehr Datenschutzfragen und ein Upload im Fitnessstudio, obwohl niemand das Foto später in Makarra braucht.
- **Eigene Kamera-Oberfläche mit AVFoundation:** viel Code für ein Foto. Die Kamera des Systems kann das schon.
- **Lesezugriff auf die ganze Mediathek:** `PhotosPicker` braucht ihn nicht.

## Folgen

- Info.plist bekommt die zwei Texte. Die Datenschutzseite erwähnt, dass Kamera und Fotos auf dem Gerät bleiben.
- Die Dauer steht nur im Bild, wenn die App den Start kennt. Die API speichert keine Dauer.
