#!/usr/bin/env python3
"""Export the plate artwork and its app, web and plugin variants on macOS."""

import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

BRAND = Path(__file__).resolve().parent
ROOT = BRAND.parent
IOS = ROOT / "ios/Makarra/Resources/Assets.xcassets"
PUBLIC = ROOT / "public"
CHAT = ROOT / "plugins/chatgpt/assets"

# Gradient stops follow plate.svg. The weight marking needs no font.
DARK = {
    "rim": "dbdbd8 b2b3b2 999a99 737474",
    "face": "a5a6a5 858686 5b5c5c",
    "weight": "f4f3ef",
}
ORANGE = {
    "rim": "ffad62 f68039 df6023 b84718",
    "face": "ef8b47 d45b21 94330f",
    "recess": "a0360d c8521a ff9c57",
    "cut": "682607 96320a f48b43",
    "weight": "ffdcad",
}
TINTED = {
    "rim": "ffffff dadada c1c1c1 aaaaaa",
    "face": "dddddd bbbbbb 999999",
    "weight": "292929",
}


def export(source, target, size, *options, transparent=False):
    fmt = "PNG32" if transparent else "PNG24"
    subprocess.run([
        "magick", source, *options, "-resize", f"{size}x{size}",
        "-gravity", "center", "-background", "none", "-extent", f"{size}x{size}",
        "-strip", f"{fmt}:{target}",
    ], check=True)


def render(folder, palette):
    ET.register_namespace("", "http://www.w3.org/2000/svg")
    ET.register_namespace("xlink", "http://www.w3.org/1999/xlink")
    svg = ET.parse(BRAND / "plate.svg")
    svg.getroot().attrib.update(width="3072", height="3072")
    for name, colors in palette.items():
        element = svg.find(f".//*[@id='{name}']")
        if name in ("weight", "stripe"):
            element.set("stroke", "#" + colors)
        else:
            for stop, color in zip(element, colors.split(), strict=True):
                stop.set("stop-color", "#" + color)
    source = folder / "plate.svg"
    png = folder / "plate.png"
    svg.write(source)
    subprocess.run(["sips", "-s", "format", "png", source, "--out", png], check=True)
    return png


def brand(name, size):
    return BRAND / f"makarra-icon{name}-{size}.png"


def generate(folder):
    for name, palette, background in [
        ("", {}, "#F4EFE6"), ("-dark", DARK, "#1c1c1e"),
        ("-graphite", {**DARK, "stripe": "ff6927"}, "#1c1c1e"),
        ("-orange", ORANGE, "#100e0d"), ("-tinted", TINTED, "#000000"),
    ]:
        plate = render(folder, palette)
        if not name:
            export(plate, BRAND / "plate.png", 1024, transparent=True)
        options = ["-background", background, "-alpha", "remove"]
        if name == "-tinted":
            options.extend(["-colorspace", "Gray"])
            export(plate, IOS / "PlateMark.imageset/PlateMark.png", 512,
                   "-colorspace", "Gray", "-trim", "+repage", transparent=True)
        export(plate, brand(name, 1024), 1024, *options)
        sizes = (512, 256, 48) if name in ("-orange", "-graphite") else (512, 256, 128, 64, 48)
        for size in sizes:
            export(brand(name, 1024), brand(name, size), size)
    for size in (1024, 512, 256, 48):
        shutil.copyfile(brand("", size), brand("-paper", size))

    for name in ("", "-dark", "-tinted", "-paper", "-graphite", "-orange"):
        automatic = name in ("", "-dark", "-tinted")
        alternate = "" if automatic else name[1:].title()
        icon = "AppIcon" + alternate
        filename = icon + (name if automatic else "") + ".png"
        shutil.copyfile(brand(name, 1024), IOS / f"{icon}.appiconset" / filename)
        if name != "-tinted":
            preview = "IconPreview" + (alternate or "Automatic")
            suffix = "-dark" if name == "-dark" else ""
            export(brand(name, 1024), IOS / f"{preview}.imageset/{preview}{suffix}.png", 180)

    watch = ROOT / "ios/MakarraWatch/Resources/Assets.xcassets"
    shutil.copyfile(brand("", 1024), watch / "AppIcon.appiconset/AppIcon.png")
    shutil.copyfile(brand("", 1024), ROOT / "docs/store/icon.png")
    shutil.copyfile(brand("", 512), ROOT / "claude-plugin/assets/icon.png")
    shutil.copyfile(brand("", 512), CHAT / "logo.png")
    shutil.copyfile(brand("-dark", 512), CHAT / "logo-dark.png")
    shutil.copyfile(brand("-orange", 48), CHAT / "icon.png")
    shutil.copyfile(brand("-dark", 48), CHAT / "icon-dark.png")
    shutil.copyfile(brand("", 64), PUBLIC / "img/icon-64.png")
    export(brand("", 1024), PUBLIC / "apple-touch-icon.png", 180)
    subprocess.run(["magick", brand("", 1024), "-define", "icon:auto-resize=32,16",
                    PUBLIC / "favicon.ico"], check=True)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as tmp:
        generate(Path(tmp))
