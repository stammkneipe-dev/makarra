#!/usr/bin/env python3
"""Generates the Makarra launcher icons from the brand PNGs.

The brand icons are flat PNGs (no vector or layered source): a full-bleed
square with the paper background baked in. The Android adaptive icon is
therefore derived from the bitmap:

- background: the paper colour sampled from the image (see values/colors.xml),
- foreground: the mark with the background keyed out. The paper is the only
  coloured thing in the image, so alpha comes from its colour cast and the mark
  colour is un-premultiplied against it,
- monochrome: the alpha mask of brand/makarra-icon-tinted-1024.png, for the
  Android 13 themed icon.

The mark is scaled so its farthest pixel sits on the 66dp safe circle of the
108dp adaptive canvas, then centred. The mipmap-anydpi-v26 XML and the colour
resource are checked in; this script writes the PNGs and the Play Store icons.

Requires ImageMagick (`magick`). Run from anywhere:

    python3 android/scripts/generate_launcher_icons.py
"""

import math
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BRAND = ROOT / "brand"
ICON = BRAND / "makarra-icon-1024.png"
TINTED = BRAND / "makarra-icon-tinted-1024.png"

SOURCE = 1024
# The adaptive icon canvas is 108dp, the safe circle 66dp across; 1dp = 4px at
# xxxhdpi, so the drawables are generated at 432px from a 1024px master.
MASTER = SOURCE
CANVAS = 432
SAFE_RADIUS = 33 / 108 * MASTER
ALPHA_THRESHOLD = 8  # 0..255, ignores the faintest anti-aliasing when measuring

APP_RES = ROOT / "android/app/src/main/res"
WEAR_RES = ROOT / "android/wear/src/main/res"
FASTLANE = ROOT / "android/fastlane/metadata/android"


def magick(*args, stdin=None):
    return subprocess.run(
        ["magick", *map(str, args)],
        input=stdin,
        capture_output=True,
        check=True,
    ).stdout


def read_rgb(path):
    return magick(path, "-depth", "8", "rgb:-")


def keyed_foreground(rgb):
    """Splits the mark from the baked-in background.

    Every background pixel is the paper colour, the mark is neutral grey, and
    an anti-aliased edge is a blend of the two. The paper's colour cast
    (max channel - min channel) therefore falls linearly with the mark's
    coverage, which gives alpha; the mark colour is the pixel
    un-premultiplied against the paper.
    """
    background = rgb[0:3]
    cast = max(background) - min(background)
    if cast == 0:
        raise SystemExit(f"{ICON} has a grey background, nothing to key out")
    out = bytearray(SOURCE * SOURCE * 4)
    for i in range(SOURCE * SOURCE):
        r, g, b = rgb[3 * i : 3 * i + 3]
        alpha = 1 - (max(r, g, b) - min(r, g, b)) / cast
        alpha = min(1.0, max(0.0, alpha))
        if alpha <= ALPHA_THRESHOLD / 255:
            continue
        out[4 * i : 4 * i + 4] = bytes(
            (
                min(255, max(0, round((r - (1 - alpha) * background[0]) / alpha))),
                min(255, max(0, round((g - (1 - alpha) * background[1]) / alpha))),
                min(255, max(0, round((b - (1 - alpha) * background[2]) / alpha))),
                round(alpha * 255),
            )
        )
    return out, background


def geometry(alpha):
    """Scale and offset that centre the mark inside the safe circle."""
    points = [(i % SOURCE, i // SOURCE) for i, a in enumerate(alpha) if a > ALPHA_THRESHOLD]
    xs = [x for x, _ in points]
    ys = [y for _, y in points]
    cx = (min(xs) + max(xs) + 1) / 2
    cy = (min(ys) + max(ys) + 1) / 2
    radius = max(math.hypot(x + 0.5 - cx, y + 0.5 - cy) for x, y in points)
    scale = SAFE_RADIUS / radius
    return scale, round(MASTER / 2 - cx * scale), round(MASTER / 2 - cy * scale)


def place(rgba, scale, left, top):
    """Scales the source and draws it centred on a transparent master canvas."""
    size = round(SOURCE * scale)
    with tempfile.TemporaryDirectory() as tmp:
        src = Path(tmp) / "src.png"
        src.write_bytes(magick("-size", f"{SOURCE}x{SOURCE}", "-depth", "8", "rgba:-", "PNG32:-", stdin=rgba))
        return magick(
            "-size", f"{MASTER}x{MASTER}", "xc:none",
            "(", src, "-resize", f"{size}x{size}", ")",
            "-geometry", f"+{left}+{top}", "-compose", "over", "-composite",
            "PNG32:-",
        )


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)
    print(f"wrote {path.relative_to(ROOT)}")


def main():
    foreground, background = keyed_foreground(read_rgb(ICON))
    monochrome = magick(TINTED, "-alpha", "extract", "-auto-level", "-depth", "8", "gray:-")
    monochrome = bytes(v for a in monochrome for v in (255, 255, 255, a))

    scale, left, top = geometry(foreground[3::4])
    paper = f"rgb({background[0]},{background[1]},{background[2]})"
    print(f"background #{background[0]:02X}{background[1]:02X}{background[2]:02X}")
    print(f"mark scale {scale:.4f}, offset {left},{top} on the {MASTER}px master")

    master_foreground = place(foreground, scale, left, top)
    master_monochrome = place(monochrome, scale, left, top)
    drawable_foreground = magick("PNG32:-", "-resize", f"{CANVAS}x{CANVAS}", "-strip", "PNG32:-", stdin=master_foreground)
    drawable_monochrome = magick("PNG32:-", "-resize", f"{CANVAS}x{CANVAS}", "-strip", "PNG32:-", stdin=master_monochrome)
    store_icon = magick(
        "-size", f"{MASTER}x{MASTER}", f"xc:{paper}",
        "PNG32:-", "-compose", "over", "-composite",
        "-resize", "512x512", "-strip", "PNG32:-",
        stdin=master_foreground,
    )

    for res in (APP_RES, WEAR_RES):
        write(res / "drawable-nodpi/ic_launcher_foreground.png", drawable_foreground)
        write(res / "drawable-nodpi/ic_launcher_monochrome.png", drawable_monochrome)
    for locale in ("de-DE", "en-US"):
        write(FASTLANE / locale / "images/icon.png", store_icon)


if __name__ == "__main__":
    main()
