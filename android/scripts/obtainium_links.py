#!/usr/bin/env python3
"""One-tap Obtainium links for Makarra — single source of truth for both configs.

Prints the redirect and bare ``obtainium://`` deep links for the two install
configs, the decoded JSON configs (``--json``), the README badge markdown
(``--badges``), and verifies the asset filters against the live GitHub release
(``--check``).

Shape follows the Obtainium directory's CONTRIBUTING
(github.com/ImranR98/apps.obtainium.imranr.dev): leave options at their
defaults, set only what is needed. Minimal top level is ``id``, ``url``,
``author``, ``name``, ``additionalSettings``; the only settings keys we emit
are ``apkFilterRegEx`` and ``about``. Both appear in the key set of a real
Obtainium export (decoded GymMane deep link), which the unit test embeds as
the known-valid reference — every emitted key must be in that set.

Verified against Obtainium ``main`` (github.com/ImranR98/Obtainium):

- ``App.fromJson`` (``lib/models/app.dart:293``) casts ``id``/``url``/
  ``author``/``name`` with ``as String`` (``:296-299``) — required.
  ``preferredApkIndex`` (``:307``), ``overrideSource`` and the rest default
  when absent, so the minimal shape parses.
- ``additionalSettings`` must be a JSON-encoded **string**:
  ``jsonDecode(json['additionalSettings'])`` (``lib/models/app.dart:309``);
  ``App.toJson`` writes ``jsonEncode(additionalSettings)`` (``:368``).
  An absent or non-string value throws.
- GitHub source reads ``apkFilterRegEx``/``invertAPKFilter``
  (``lib/app_sources/github.dart:718-719``); ``includePrereleases`` (``:805``),
  ``fallbackToOlderReleases`` (``:807``), ``filterReleaseTitlesByRegEx``
  (``:809-812``), ``filterReleaseNotesByRegEx`` (``:815-818``),
  ``verifyLatestTag`` (``:820``) and ``sortMethodChoice`` (``:824``) all
  default to off/unset when absent — we rely on those defaults. Our APKs are
  universal builds, so there is no ``autoApkFilterByArch`` either.

Badge links use the directory's redirect form
``https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/<encoded>``
(their CONTRIBUTING). Per their BADGING notes — and the live page — that
page loads Plausible analytics and AdSense before forwarding, or shows a
"get Obtainium" prompt when the app is missing. The bare ``obtainium://``
links skip that hop.
"""

import argparse
import json
import re
import sys
import urllib.error
import urllib.parse
import urllib.request

REPO_URL = "https://github.com/stammkneipe-dev/makarra"
REPO_SLUG = "stammkneipe-dev/makarra"
AUTHOR = "stammkneipe-dev"
APP_ID = "dev.stammkneipe.makarra"
REDIRECT_PREFIX = "https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/"
USER_AGENT = "makarra-obtainium-links/1.0 (+https://github.com/stammkneipe-dev/makarra)"

# Same regexes as docs/android/release.md ("Obtainium setup"). The suffix
# group covers pre-release tags such as android-v0.2.0-rc1.
FOSS_REGEX = r"makarra-[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?-foss\.apk$"
PLAY_REGEX = r"makarra-[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?-play\.apk$"

# Both configs share APP_ID: a device can hold only one of them at a time.
CONFIGS = [
    {
        "key": "play",
        "name": "Makarra",
        "apkFilterRegEx": PLAY_REGEX,
        "about": (
            "Trainingslog fürs Studio — Konto-Sync über makarra.stammkneipe.dev, "
            "ohne Werbung und ohne Tracking, mit Watch-Link."
        ),
        "badge_label": "Obtainium – mit Watch",
    },
    {
        "key": "foss",
        "name": "Makarra (ohne Google)",
        "apkFilterRegEx": FOSS_REGEX,
        "about": (
            "Trainingslog fürs Studio ohne Google-Dienste und ohne Watch-Link — "
            "Konto-Sync über makarra.stammkneipe.dev, ohne Werbung und ohne Tracking."
        ),
        "badge_label": "Obtainium – ohne Google",
    },
]


def app_config(entry):
    """Build one minimal Obtainium app config dict for a CONFIGS entry."""
    settings = {
        "apkFilterRegEx": entry["apkFilterRegEx"],
        "about": entry["about"],
    }
    return {
        "id": APP_ID,
        "url": REPO_URL,
        "author": AUTHOR,
        "name": entry["name"],
        "additionalSettings": json.dumps(settings, separators=(",", ":")),
    }


def encode_config(config):
    """Percent-encode a config the way an ``obtainium://app/`` link carries it."""
    blob = json.dumps(config, separators=(",", ":"))
    return urllib.parse.quote(blob, safe="")


def bare_link(entry):
    return f"obtainium://app/{encode_config(app_config(entry))}"


def redirect_link(entry):
    return f"{REDIRECT_PREFIX}{encode_config(app_config(entry))}"


def badge_markdown(entry):
    """README badge: shields.io image (no vendored Obtainium asset) over the redirect link."""
    label = urllib.parse.quote(entry["badge_label"], safe="")
    # #6438B5 is Obtainium's own theme color (apps.obtainium.imranr.dev).
    image = f"https://img.shields.io/badge/{label}-6438B5?style=flat-square"
    return f"[![{entry['badge_label']}]({image})]({redirect_link(entry)})"


def matching_assets(regex, asset_names):
    """Asset names the Dart ``RegExp.hasMatch`` would keep: an unanchored search."""
    return [name for name in asset_names if re.search(regex, name)]


def fetch_release(tag=None):
    suffix = f"/tags/{tag}" if tag else "/latest"
    url = f"https://api.github.com/repos/{REPO_SLUG}/releases{suffix}"
    request = urllib.request.Request(
        url,
        headers={"User-Agent": USER_AGENT, "Accept": "application/vnd.github+json"},
    )
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def check(tag=None):
    """Assert each config's apkFilterRegEx matches exactly one release asset."""
    try:
        release = fetch_release(tag)
    except (urllib.error.URLError, urllib.error.HTTPError, TimeoutError) as error:
        print(f"error: fetching release failed: {error}", file=sys.stderr)
        return 2
    asset_names = [asset["name"] for asset in release.get("assets", [])]
    ok = True
    for entry in CONFIGS:
        matches = matching_assets(entry["apkFilterRegEx"], asset_names)
        if len(matches) != 1:
            ok = False
            print(
                f"FAIL {entry['name']}: apkFilterRegEx matched {len(matches)} assets "
                f"(expected exactly 1): {matches or 'none'}\n"
                f"     regex: {entry['apkFilterRegEx']}\n"
                f"     assets: {asset_names}",
                file=sys.stderr,
            )
        else:
            print(f"ok   {entry['name']}: {matches[0]}")
    print(f"release: {release.get('tag_name')} {release.get('html_url')}")
    return 0 if ok else 1


def render_links():
    lines = []
    for entry in CONFIGS:
        lines.append(f"{entry['name']}:")
        lines.append(f"  redirect: {redirect_link(entry)}")
        lines.append(f"  obtainium: {bare_link(entry)}")
    return "\n".join(lines)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument(
        "--check",
        action="store_true",
        help="query the latest GitHub release and assert each apkFilterRegEx "
        "matches exactly one asset (exit non-zero otherwise)",
    )
    parser.add_argument(
        "--tag",
        help="release tag to check instead of the latest release (with --check)",
    )
    parser.add_argument(
        "--json", action="store_true", help="print the decoded config JSON objects"
    )
    parser.add_argument(
        "--badges",
        action="store_true",
        help="print the README badge markdown lines",
    )
    parser.add_argument("--write", metavar="PATH", help="write the output to PATH")
    args = parser.parse_args(argv)

    if args.check:
        return check(args.tag)
    if args.json:
        text = json.dumps(
            [app_config(entry) for entry in CONFIGS], indent=2, ensure_ascii=False
        )
    elif args.badges:
        text = "\n".join(badge_markdown(entry) for entry in CONFIGS)
    else:
        text = render_links()
    if args.write:
        with open(args.write, "w", encoding="utf-8") as handle:
            handle.write(text + "\n")
    else:
        print(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
