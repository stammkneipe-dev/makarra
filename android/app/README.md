# `:app`

Phone-App: Compose, Navigation, manuelles `AppGraph`, Anmeldung. Vertrag: `docs/android/PLAN.md`.

```bash
./gradlew :app:assemblePlayDebug :app:testPlayDebugUnitTest
./gradlew :app:pixel6Api36PlayDebugAndroidTest   # Gerätetest, nicht Teil von check
```

Debug gegen `wrangler dev` im Emulator: `./gradlew :app:installPlayDebug -Pmakarra.baseUrl=http://10.0.2.2:8787`. Klartext ist nur im Debug-Build und nur für `10.0.2.2` erlaubt.
