# ADR-021 Wear OS als Begleiter, ohne eigenes API

## Kontext

Auf der Apple Watch zeichnet Makarra das Krafttraining auf und schickt Sätze an das iPhone (ADR-014). Die Uhr hat keinen Token und ruft `/api` nicht auf. Das iPhone ist der Besitzer des Entwurfs und speichert erst nach `POST /api/sessions`. Dieselbe Grenze soll auf Wear OS gelten. Google beschreibt den Data Layer für die Fernbedienung zwischen Uhr und Phone, und die eigene Cloud für das Speichern des Trainings.

## Entscheidung

- **Begleiter, nicht standalone.** `com.google.android.wearable.standalone` ist `false`. Ein Training startet auf dem Phone. Die Uhr zeigt den offenen Satz, den Pause-Countdown, den Stopper und den Puls. Beenden und Verwerfen passieren auf dem Phone.
- **Dieselbe `applicationId`.** Phone und Uhr heißen `dev.stammkneipe.makarra` und sind mit demselben Schlüssel signiert. Der Data Layer lässt sonst nichts durch. Eine Play-Listung, die Uhr steckt im App-Bundle des Phones (`wearApp`).
- **DataClient, nicht MessageClient, für den Zustand.** `/makarra/snapshot` ist der letzte `WatchContext` und überlebt eine Trennung, analog zu `updateApplicationContext`. `/makarra/outbox` ist die Befehlsliste der Uhr, analog zu `transferUserInfo`. `MessageClient` weckt die Gegenseite nur, wenn sie verbunden ist. Nachrichten ohne Wiederholung sind der falsche Kanal für Sätze.
- **Die Uhr puffert.** Jeder Tipp geht sofort in die lokale Ansicht und in die Outbox. Das Phone wendet jede Befehls-Id einmal an, in Reihenfolge, zum Zeitpunkt des Tippens. Nach 10 Sekunden ohne Bestätigung zeigt die Uhr „Nicht verbunden“. Höchstens 60 offene Sätze im Snapshot, höchstens 128 gemerkte Ids. Dieselben Grenzen wie `WatchSnapshot` und `CommandLedger` in `ios/Shared/WatchProtocol.swift`.
- **Puls und Session auf der Uhr.** `ExerciseClient` mit Krafttraining, Vordergrunddienst vom Typ `health`, ohne Standort. Eine Ongoing Activity hängt an der Benachrichtigung (Wear-Qualitätsregel WO-V4). Der Puls im Snapshot ist der letzte Wert und wechselt höchstens alle 5 Sekunden. Die Serie für Health Connect geht am Ende als Data-Layer-Asset, nicht in jedem Snapshot.
- **Health Connect schreibt nur das Phone**, nach erfolgreichem `POST`. Die Uhr beendet `ExerciseClient` und legt keinen Health-Connect-Satz an. `clientRecordId` ist die `client_request_id`, `clientRecordVersion` 2, falls die Plattform doch einen Satz unter derselben App-Id angelegt hat.
- **Rückfall nach 8 Sekunden.** Meldet die Uhr den Start nicht, wird `recorder` zu `Phone`. Die Uhr verwirft eine Session, deren Snapshot `Phone` sagt oder eine andere `client_request_id` trägt. Ungebunden verwirft sie nach 60 Sekunden. Dieselben Fristen wie ADR-014.
- **Pause.** Die Uhr vibriert am Pausenende, solange die Exercise-Session läuft. Das Phone plant dann keine Benachrichtigung. Der Gong auf dem Phone bleibt, wenn die App vorne ist.
- **Eine Kachel.** Sie zeigt das laufende Training, sonst die Kraft-Zahl der Woche, und verweist auf die Ongoing Activity. Aktualisierung höchstens einmal pro Minute. Komplikationen sind keine Pflicht und kommen nicht in diesen Plan.

## Abgelehnt

- **Standalone mit eigenem Login.** Zweiter Token, zweites Offline-Logbuch, doppeltes `POST`. Der Data Layer ist die Fernbedienung, die API bleibt auf dem Phone.
- **MessageClient als einziger Kanal.** Ohne Verbindung ist die Nachricht weg. Der Entwurf darf keinen Satz verlieren.
- **Standort.** Krafttraining in der Halle braucht ihn nicht. Die Health-Apps-Policy will keine ungenutzte Berechtigung.
- **Die Uhr ruft `/api` auf.** ADR-014 hat das für watchOS ausgeschlossen. Dieselbe Grenze.
- **Horologist.** Die Play-Services-Clients reichen. Eine weitere Bibliothek erklärt den Data Layer nicht.

## Folgen

- Ohne Uhr verhält sich die App wie ein reines Phone: Entwurf, Pause, `POST`, Health Connect ohne Puls.
- Die Typen `WatchSnapshot`, `WatchCommand` und `WatchContext` liegen in `:core:model`, damit Phone und Uhr nicht zwei Protokolle erfinden.
- `targetSdk` 36 erfüllt die Play-Pflicht für Wear (API 35 oder höher ab dem 31. August 2026).
- Henry hat am 2026-12-06 den einen Play-Eintrag bestätigt: `applicationId` `dev.stammkneipe.makarra` für Phone und Uhr, Uhr über `wearApp`, Play App Signing. Er legt Eintrag und Upload-Key an. Agenten öffnen weder Play Console noch Google Cloud.
