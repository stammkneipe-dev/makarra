# Makarra app icon

[plate.svg](plate.svg) draws the grey plate and its weight marking. The two grips stay
visible at 40 px, even under a circular launcher mask. Graphite adds an orange ring.

Run both commands from the repository root on macOS with Python 3.10+, `sips` and ImageMagick 7:

```sh
python3 brand/generate_icons.py
python3 android/scripts/generate_launcher_icons.py
```

The first command exports the opaque icons, picker previews, transparent share mark and
`plate.png`. The second places that transparent plate on the Android adaptive canvas and
uses the tinted icon's brightness for themed icons. It also copies the 512 px icon to each
Play locale. The [store compositor](../docs/android/screenshots.md) draws the banners.

Artwork © 2026 Henry Sachs, [CC BY 4.0](../LICENSES/CC-BY-4.0.txt). See [REUSE.toml](../REUSE.toml).
