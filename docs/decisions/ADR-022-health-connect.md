# ADR-022 Health Connect statt einer eigenen Gesundheitsdatenbank

## Kontext

Das iPhone liest Rad- und Schwimmtrainings und Körpergewicht aus HealthKit und schreibt Krafttraining und Wiegungen zurück (`ios/Makarra/Services/HealthSync.swift`, ADR-014, ADR-017). Eigene Proben werden beim Import übersprungen. Die Kennung ist `hk-` plus UUID. Ein zweiter Import ist ein Idempotenz-Treffer. Android hat dafür Health Connect.

## Entscheidung

- **Schreiben nach dem Server.** Erst ein erfolgreiches `POST` oder `PATCH`, dann Health Connect. Schlägt das Netz fehl, bleibt der Entwurf liegen und es entsteht kein halber Gesundheitssatz.
- **Sätze.** `ExerciseSessionRecord` für Kraft (`EXERCISE_TYPE_STRENGTH_TRAINING`), Rad (`EXERCISE_TYPE_BIKING_STATIONARY`, fällt das auf einem Gerät weg: `EXERCISE_TYPE_BIKING`) und Schwimmen (`EXERCISE_TYPE_SWIMMING_POOL`, ohne Bahnlänge `EXERCISE_TYPE_SWIMMING_OPEN_WATER`). Dazu `ActiveCaloriesBurnedRecord`, wenn `kcal` gesetzt ist, `DistanceRecord`, wenn eine Strecke gesetzt ist, `HeartRateRecord` aus der Serie der Uhr, `WeightRecord` für eine Wiegung aus der App. Keine Segmente und keine Runden: HealthKit schreibt auch nur ein Workout.
- **Deduplizieren.** `clientRecordId` ist die `client_request_id`, `clientRecordVersion` 1 vom Phone und 2, wenn die Uhr-Session dieselbe Id schon hinterlegt hat. Import filtert `dataOrigin` auf das eigene Paket und überspringt diese Proben. Import-Ids sind `hc-` plus Record-Id, kleingeschrieben.
- **Lesen, nur im Vordergrund.** Rad, Schwimmen, Gewicht. Keine Schritte, kein Schlaf, kein Kraft-Import. Fenster 30 Tage, wie HealthKit. Damit entfallen `READ_HEALTH_DATA_HISTORY` und `READ_HEALTH_DATA_IN_BACKGROUND`. Der Changes-Token liegt in DataStore. Ein `409` am Gewichtstag wird ein `PATCH`, wie in `HealthSync.save`.
- **Berechtigungen.** Genau die Typen oben, Lesen und Schreiben getrennt. Eine Begründungsseite vor dem Systemdialog, dazu die beiden Intent-Filter aus der aktuellen Health-Connect-Einführung (`ACTION_SHOW_PERMISSIONS_RATIONALE` und `VIEW_PERMISSION_USAGE` mit `HEALTH_PERMISSIONS`). Die Seite verlinkt `https://privacy.stammkneipe.dev/makarra/`.
- **Ohne Freigabe läuft die App.** Wie auf iOS ist Health optional. `recorder` ist dann `Off`, und es wird nichts geschrieben.

## Abgelehnt

- **Hintergrundlesen.** iOS importiert beim Öffnen der Seite. Ein Hintergrundrecht ist eine zusätzliche Play-Erklärung ohne Nutzen für drei Nutzer.
- **History-Recht.** 30 Tage sind die Standardfrist und decken den iOS-Lookback. Älteres holt niemand nach.
- **Segmente pro Satz.** Die Entwürfe haben keine verlässlichen Satz-Zeitstempel, und HealthKit hat sie auch nicht. Ein Satz in Health Connect ist das ganze Training.
- **Die Uhr schreibt Health Connect selbst.** Zwei Schreiber, zwei Sessions. ADR-021 lässt nur das Phone schreiben.
- **Health-Connect-Alpha 1.2.** Katalog pinnt das stabile 1.1.0.

## Folgen

- Play Console: Health-Apps-Formular, Data Safety, dieselbe Privacy-Policy-URL in der Listung und in der Begründungsseite. Das ist Henrys Schritt, kein Agent legt die Listung an.
- Manifest-Rechte und das Formular müssen dieselben Typen nennen, sonst verweigert Health Connect den Zugriff nach dem Review.
- Der Android-Client erfindet keine Backend-Felder. `client_request_id` trägt die Import-Id.
