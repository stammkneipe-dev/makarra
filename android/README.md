# Makarra für Android

Native Phone-App und Wear-OS-Begleiter. Der Vertrag steht in [docs/android/PLAN.md](../docs/android/PLAN.md). Entscheidungen: ADR-020 bis ADR-023.

```bash
cd android
./gradlew :core:model:check
```

`mise run check` prüft den Worker und kennt dieses Verzeichnis nicht. Neue Bibliotheken stehen in [docs/android/dependencies.md](../docs/android/dependencies.md) und in `gradle/libs.versions.toml`.

Heute hängt Gradle `:core:model`, `:core:network`, `:core:data` und `:app` ein. Die übrigen Module sind README-Stubs, bis die passende Phase sie anlegt.
