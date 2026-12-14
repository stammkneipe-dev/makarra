#!/usr/bin/env python3
"""Encoding tests for obtainium_links.py (offline, stdlib unittest only).

Run from the repo root:

    python3 -m unittest discover -s android/scripts -p 'test_obtainium_links.py'
"""

import importlib.util
import json
import unittest
import urllib.parse
from pathlib import Path

_spec = importlib.util.spec_from_file_location(
    "obtainium_links", Path(__file__).parent / "obtainium_links.py"
)
links = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(links)

# Known-valid key sets from a real Obtainium export (decoded GymMane deep
# link, works on devices). Our configs are minimal by design (directory
# CONTRIBUTING: leave options at defaults); every key we emit must appear in
# these sets, and apkFilterRegEx must be present.
KNOWN_VALID_TOP_LEVEL_KEYS = {
    "id",
    "url",
    "author",
    "name",
    "preferredApkIndex",
    "additionalSettings",
    "overrideSource",
}
KNOWN_VALID_ADDITIONAL_SETTINGS_KEYS = {
    "includePrereleases",
    "fallbackToOlderReleases",
    "filterReleaseTitlesByRegEx",
    "filterReleaseNotesByRegEx",
    "verifyLatestTag",
    "dontSortReleasesList",
    "useLatestAssetDateAsReleaseDate",
    "trackOnly",
    "versionExtractionRegEx",
    "matchGroupToUse",
    "versionDetection",
    "releaseDateAsVersion",
    "useVersionCodeAsOSVersion",
    "apkFilterRegEx",
    "invertAPKFilter",
    "autoApkFilterByArch",
    "appName",
    "shizukuPretendToBeGooglePlay",
    "allowInsecure",
    "exemptFromBackgroundUpdates",
    "skipUpdateNotifications",
    "about",
}
REQUIRED_TOP_LEVEL_KEYS = {"id", "url", "author", "name", "additionalSettings"}


def decode_bare(entry):
    link = links.bare_link(entry)
    assert link.startswith("obtainium://app/")
    return json.loads(urllib.parse.unquote(link[len("obtainium://app/") :]))


class EncodingTest(unittest.TestCase):
    def test_round_trip_same_json(self):
        for entry in links.CONFIGS:
            with self.subTest(config=entry["key"]):
                self.assertEqual(decode_bare(entry), links.app_config(entry))

    def test_emitted_keys_are_known_valid(self):
        for entry in links.CONFIGS:
            with self.subTest(config=entry["key"]):
                config = decode_bare(entry)
                self.assertTrue(set(config) <= KNOWN_VALID_TOP_LEVEL_KEYS)
                self.assertTrue(REQUIRED_TOP_LEVEL_KEYS <= set(config))
                settings = json.loads(config["additionalSettings"])
                self.assertTrue(set(settings) <= KNOWN_VALID_ADDITIONAL_SETTINGS_KEYS)
                self.assertIn("apkFilterRegEx", settings)
                # Minimal by design: nothing beyond the filter and the about text.
                self.assertEqual(set(settings), {"apkFilterRegEx", "about"})

    def test_additional_settings_is_a_string(self):
        for entry in links.CONFIGS:
            with self.subTest(config=entry["key"]):
                settings = decode_bare(entry)["additionalSettings"]
                self.assertIsInstance(settings, str)
                parsed = json.loads(settings)
                self.assertEqual(parsed["apkFilterRegEx"], entry["apkFilterRegEx"])
                self.assertEqual(parsed["about"], entry["about"])
                self.assertTrue(parsed["about"])

    def test_required_fromjson_fields(self):
        # App.fromJson casts id/url/author/name as String (app.dart:296-299).
        for entry in links.CONFIGS:
            with self.subTest(config=entry["key"]):
                config = decode_bare(entry)
                for field in ("id", "url", "author", "name"):
                    self.assertIsInstance(config[field], str)
                self.assertEqual(config["id"], "dev.stammkneipe.makarra")
                self.assertEqual(config["url"], links.REPO_URL)
                self.assertEqual(config["name"], entry["name"])

    def test_redirect_link_decodes_to_same_config(self):
        for entry in links.CONFIGS:
            with self.subTest(config=entry["key"]):
                redirect = links.redirect_link(entry)
                self.assertTrue(redirect.startswith(links.REDIRECT_PREFIX))
                blob = redirect[len(links.REDIRECT_PREFIX) :]
                self.assertEqual(
                    json.loads(urllib.parse.unquote(blob)), links.app_config(entry)
                )

    def test_regexes_disjoint_and_cover_rc(self):
        foss = next(e for e in links.CONFIGS if e["key"] == "foss")
        play = next(e for e in links.CONFIGS if e["key"] == "play")
        names = [
            "makarra-0.1.0-foss.apk",
            "makarra-0.1.0-play.apk",
            "makarra-0.2.0-rc1-foss.apk",
            "makarra-0.2.0-rc1-play.apk",
            "SHA256SUMS.txt",
        ]
        self.assertEqual(
            links.matching_assets(foss["apkFilterRegEx"], names),
            ["makarra-0.1.0-foss.apk", "makarra-0.2.0-rc1-foss.apk"],
        )
        self.assertEqual(
            links.matching_assets(play["apkFilterRegEx"], names),
            ["makarra-0.1.0-play.apk", "makarra-0.2.0-rc1-play.apk"],
        )

    def test_same_package_id_both_configs(self):
        ids = {links.app_config(entry)["id"] for entry in links.CONFIGS}
        self.assertEqual(ids, {"dev.stammkneipe.makarra"})

    def test_badge_markdown(self):
        for entry in links.CONFIGS:
            with self.subTest(config=entry["key"]):
                badge = links.badge_markdown(entry)
                self.assertIn(entry["badge_label"], badge)
                self.assertIn("img.shields.io/badge/", badge)
                self.assertIn(links.redirect_link(entry), badge)


if __name__ == "__main__":
    unittest.main()
