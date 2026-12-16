#!/usr/bin/env python3
"""Capture Android store screenshots and compose store cards (docs/android/screenshots.md).

No Python packages and no network: the capture drives the debug-only DemoActivity
through StoreScreenshotTest on a running emulator; the compositor shells out to
ImageMagick (`magick`, must be on PATH). Nothing is uploaded anywhere.

Usage (from the repository root):
    python3 android/scripts/store_screenshots.py capture [--build] [--device emulator-5580]
    python3 android/scripts/store_screenshots.py compose
    python3 android/scripts/store_screenshots.py all [--build]
    python3 android/scripts/store_screenshots.py verify-release
"""

from __future__ import annotations

import argparse
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ANDROID = ROOT / "android"
APP_ID = "dev.stammkneipe.makarra"
TEST_CLASS = "dev.stammkneipe.makarra.StoreScreenshotTest"
RUNNER = "androidx.test.runner.AndroidJUnitRunner"
RAW_DIR = ANDROID / "build" / "store-screenshots" / "raw"
DEVICE_DIR = f"/sdcard/Android/data/{APP_ID}/files/store_screenshots"

# Brand tokens (docs/ios/design-tokens.md via MakarraTheme.kt).
PAPER = "#F4EFE6"
INK = "#1F1B16"
KRAFT = "#D9481C"
DARK_BG = "#121212"
DARK_INK = "#EDEAE4"

# (scene, de headline, en headline, de OCR needle, en OCR needle)
SCENES = [
    ("overview", "Heute starten\nund dranbleiben", "Start today\nand stay on track", "Heute", "today"),
    ("live", "Satz abhaken, Pause\nläuft von selbst", "Check off a set,\nthe rest timer starts", "berspringen", "Skip rest"),
    ("stats", "Deine Zahlen\nim Blick", "Your numbers\nat a glance", "Statistik", "Stats"),
    ("heatmap", "Dein Jahr\nim Blick", "Your year\nat a glance", "Trainingskalender", "Training calendar"),
    ("builder", "Tippe, was du\ntrainierst", "Tap what\nyou train", "Muskelgruppen", "Muscle groups"),
    ("plan", "Pläne, die sich\nselbst füllen", "Plans that\nfill themselves", "Plane", "Plans"),
    ("history", "Jedes Training,\nfür immer protokolliert", "Every workout,\nlogged for good", "Verlauf", "History"),
    ("settings", "Ohne Werbung,\nohne Abo", "No ads,\nno subscription", "Einstellungen", "Settings"),
]
LOCALES = ["de-DE", "en-US"]
OCR_LANG = {"de-DE": "deu", "en-US": "eng"}


def run(cmd: list[str], *, check: bool = True) -> subprocess.CompletedProcess[str]:
    print("+", " ".join(cmd), flush=True)
    return subprocess.run(cmd, check=check, capture_output=True, text=True, cwd=ROOT)


def adb(android_home: str, device: str, *args: str) -> subprocess.CompletedProcess[str]:
    return run([str(Path(android_home) / "platform-tools" / "adb"), "-s", device, *args])


def build_debug() -> None:
    env = dict(os.environ)
    java_home = env.get("JAVA_HOME") or subprocess.run(
        ["mise", "where", "java@temurin-21"], capture_output=True, text=True, check=True
    ).stdout.strip()
    env["JAVA_HOME"] = java_home
    print("+ ./gradlew :app:assemblePlayDebug :app:assemblePlayDebugAndroidTest", flush=True)
    subprocess.run(
        ["./gradlew", ":app:assemblePlayDebug", ":app:assemblePlayDebugAndroidTest", "--console=plain"],
        check=True, cwd=ANDROID, env=env,
    )


def capture(device: str, android_home: str) -> None:
    if shutil.which("magick") is None:
        sys.exit("magick (ImageMagick) not on PATH; install it (brew install imagemagick)")
    app_apk = ANDROID / "app/build/outputs/apk/play/debug/app-play-debug.apk"
    test_apk = ANDROID / "app/build/outputs/apk/androidTest/play/debug/app-play-debug-androidTest.apk"
    for apk in (app_apk, test_apk):
        if not apk.exists():
            sys.exit(f"missing {apk}; run with --build first")
    adb(android_home, device, "install", "-r", str(app_apk))
    adb(android_home, device, "install", "-r", str(test_apk))
    for locale in LOCALES:
        adb(android_home, device, "shell", "cmd", "locale", "set-app-locales", APP_ID, "--locales", locale)
        for dark in ("false", "true"):
            mode = "dark" if dark == "true" else "light"
            for scene, _, _, _, _ in SCENES:
                out = RAW_DIR / locale / mode / f"{scene}.png"
                out.parent.mkdir(parents=True, exist_ok=True)
                adb(android_home, device, "shell",
                    "am", "instrument", "-w", "-e", "class", TEST_CLASS,
                    "-e", "scene", scene, "-e", "dark", dark,
                    f"{APP_ID}.test/{RUNNER}")
                adb(android_home, device, "pull", f"{DEVICE_DIR}/{scene}-{mode}.png", str(out))
                verify_png(out, locale, scene)


def verify_png(path: Path, locale: str, scene: str) -> None:
    ident = run(["magick", "identify", "-format", "%wx%h", str(path)]).stdout.strip()
    width, height = (int(v) for v in ident.split("x"))
    if (width, height) != (1080, 2400):
        sys.exit(f"{path}: expected 1080x2400, got {ident}")
    mean = float(run(["magick", "identify", "-format", "%[fx:mean*255]", str(path)]).stdout)
    if mean < 5:
        sys.exit(f"{path}: looks blank (mean {mean})")
    needle = next(s[3] if locale.startswith("de") else s[4] for s in SCENES if s[0] == scene)
    if shutil.which("tesseract"):
        langs = run(["tesseract", "--list-langs"], check=False).stdout
        lang = OCR_LANG[locale] if OCR_LANG[locale] in langs else "eng"
        text = run(["tesseract", str(path), "stdout", "-l", lang], check=False).stdout
        if needle.lower() not in text.lower():
            sys.exit(f"{path}: OCR does not contain {needle!r}\n{text[:400]}")
    print(f"OK {path} ({ident}, mean {mean:.0f})")


def font() -> str:
    for candidate in ("/Library/Fonts/Arial Unicode.ttf", "/System/Library/Fonts/Supplemental/Arial.ttf"):
        if Path(candidate).exists():
            return candidate
    found = shutil.which("fc-match")
    if found:
        name = subprocess.run([found, "-f", "%{file}", "sans-serif:bold"],
                              capture_output=True, text=True, check=False).stdout.strip()
        if name and Path(name).exists():
            return name
    sys.exit("no font with umlauts found; install Arial Unicode or DejaVu Sans")


def compose_card(raw: Path, headline: str, dark: bool, out: Path) -> None:
    bg = DARK_BG if dark else PAPER
    ink = DARK_INK if dark else INK
    out.parent.mkdir(parents=True, exist_ok=True)
    shot = RAW_DIR / ".tmp-shot.png"
    run(["magick", str(raw), "-resize", "920x2044", str(shot)])
    frame = "#2E2E2E" if dark else INK
    run([
        "magick", "-size", "1080x2400", f"xc:{bg}",
        "-fill", KRAFT, "-draw", "rectangle 0,0 1080,14",
        "-fill", frame, "-draw", "roundrectangle 64,318 1016,2386 56,56",
        "-fill", ink, "-font", font(), "-pointsize", "62",
        "-gravity", "NorthWest", "-annotate", "+56+52", headline,
        str(shot), "-geometry", "+80+337", "-composite",
        str(out),
    ])


def compose_feature_graphic(tagline: str, out: Path, icon: Path, dark: bool = False) -> None:
    out.parent.mkdir(parents=True, exist_ok=True)
    icon_small = RAW_DIR / ".tmp-icon.png"
    run(["magick", str(icon), "-resize", "330x330", str(icon_small)])
    bg = DARK_BG if dark else PAPER
    title = DARK_INK if dark else INK
    accent = "#FF6A3D" if dark else KRAFT
    run([
        "magick", "-size", "1024x500", f"xc:{bg}",
        "-fill", KRAFT, "-draw", "rectangle 0,486 1024,500",
        str(icon_small), "-geometry", "+64+85", "-composite",
        "-fill", title, "-font", font(), "-pointsize", "120",
        "-gravity", "NorthWest", "-annotate", "+440+120", "Makarra",
        "-fill", accent, "-pointsize", "44",
        "-annotate", "+444+290", tagline,
        str(out),
    ])


def compose() -> None:
    if shutil.which("magick") is None:
        sys.exit("magick (ImageMagick) not on PATH; install it (brew install imagemagick)")
    icon = ROOT / "brand" / "makarra-icon-1024.png"
    taglines = {"de-DE": "Dein Trainingslog fürs Studio", "en-US": "Your gym log"}
    for locale in LOCALES:
        images = ANDROID / "fastlane/metadata/android" / locale / "images"
        shots = images / "phoneScreenshots"
        shots.mkdir(parents=True, exist_ok=True)
        # Play wants a 512² store icon; the README icon stays the full 1024² brand file.
        run(["magick", str(icon), "-resize", "512x512", str(images / "icon.png")])
        # Light feature graphic: the icon's paper tile blends into the paper ground;
        # on dark it reads as a sticker block. Verified visually, light wins here.
        compose_feature_graphic(taglines[locale], images / "featureGraphic.png", icon)
        readme_locale = "de" if locale.startswith("de") else "en"
        for index, (scene, de_head, en_head, _, _) in enumerate(SCENES, start=1):
            head = de_head if locale.startswith("de") else en_head
            # Fastlane phoneScreenshots: the dark set (one set per locale in the stores).
            compose_card(RAW_DIR / locale / "dark" / f"{scene}.png", head, True,
                         shots / f"{index}.png")
            for mode, dark in (("light", False), ("dark", True)):
                suffix = "" if mode == "light" else "-dark"
                cards = ROOT / "docs/store" / f"cards-{readme_locale}{suffix}"
                cards.mkdir(parents=True, exist_ok=True)
                tmp = RAW_DIR / ".tmp-card.png"
                compose_card(RAW_DIR / locale / mode / f"{scene}.png", head, dark, tmp)
                run(["magick", str(tmp), "-resize", "560x", "-quality", "82",
                     str(cards / f"{index:02d}-{scene}.jpg")])
                plain = ROOT / "docs/store" / f"plain-{readme_locale}{suffix}"
                plain.mkdir(parents=True, exist_ok=True)
                run(["magick", str(RAW_DIR / locale / mode / f"{scene}.png"),
                     "-resize", "540x", str(plain / f"{index:02d}-{scene}.png")])
    shutil.copyfile(icon, ROOT / "docs/store" / "icon.png")
    compose_feature_graphic(taglines["de-DE"], ROOT / "docs/store" / "banner-de.png", icon)
    compose_feature_graphic(taglines["en-US"], ROOT / "docs/store" / "banner-en.png", icon)
    print("composed fastlane images, README cards, banner")


def verify_release() -> None:
    """Fail if DemoActivity (debug-only) leaks into a release APK."""
    apks = sorted(ANDROID.glob("app/build/outputs/apk/**/release/*.apk"))
    candidates = [a for a in apks if "unsigned" in a.name] or apks
    if not candidates:
        sys.exit("no release APK found; build :app:assembleFossRelease first")
    needle = b"DemoActivity"
    for apk in candidates:
        with zipfile.ZipFile(apk) as zf:
            for name in zf.namelist():
                if name.endswith(".dex") and needle in zf.read(name):
                    sys.exit(f"FAIL {apk}: {name} contains DemoActivity")
        with zipfile.ZipFile(apk) as zf:
            manifest = zf.read("AndroidManifest.xml")
        if b"DemoActivity" in manifest:
            sys.exit(f"FAIL {apk}: binary manifest mentions DemoActivity")
        print(f"OK {apk.name}: no DemoActivity in dex or manifest")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["capture", "compose", "all", "verify-release"])
    parser.add_argument("--build", action="store_true", help="assemble debug APKs before capture")
    parser.add_argument("--device", default="emulator-5580")
    parser.add_argument("--android-home", default=os.environ.get("ANDROID_HOME", str(Path.home() / "Library/Android/sdk")))
    args = parser.parse_args()
    if args.command in ("capture", "all"):
        if args.command == "all" and args.build:
            build_debug()
        elif args.build:
            build_debug()
        capture(args.device, args.android_home)
    if args.command in ("compose", "all"):
        compose()
    if args.command == "verify-release":
        verify_release()


if __name__ == "__main__":
    main()
