#!/usr/bin/env python3
"""Distribute an uploaded TestFlight build to internal and external beta groups.

Upload alone (xcodebuild -exportArchive) only reaches internal testers. This
step, stdlib + openssl only (no PyJWT/cryptography dependency):
  find build by version+build number, poll processingState=VALID,
  set usesNonExemptEncryption from the app Info.plist when it differs,
  upsert de-DE What-to-Test text, add build to every beta group (internal
  groups with hasAccessToAllBuilds are skipped: they get every build),
  submit for Beta App Review if an external group is targeted.
Idempotent: membership/localization/submission are checked first and a 409
(already submitted/assigned) is treated as success. --dry-run and --list
perform GET requests only. The private key and JWT are never printed.
"""

import argparse
import base64
import json
import os
import plistlib
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

API = "https://api.appstoreconnect.apple.com/v1"
IOS = Path(__file__).resolve().parents[1]
REPO = IOS.parent
DEFAULT_BUNDLE = "dev.stammkneipe.makarra"
WHATS_NEW_MAX = 2000


def b64url(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def der_to_raw(der):
    # ECDSA-Sig-Value ::= SEQUENCE { r INTEGER, s INTEGER }; JWS needs r||s, 32 bytes each.
    if len(der) < 8 or der[0] != 0x30:
        raise ValueError("unexpected ECDSA signature encoding")
    pos = 2
    if der[1] & 0x80:  # long-form length (not expected at this size, be tolerant)
        pos += der[1] & 0x7F
    out = b""
    for _ in range(2):
        if der[pos] != 0x02:
            raise ValueError("unexpected ECDSA signature encoding")
        length = der[pos + 1]
        value = der[pos + 2 : pos + 2 + length].lstrip(b"\x00")
        out += value.rjust(32, b"\x00")
        pos += 2 + length
    if len(out) != 64:
        raise ValueError("unexpected ECDSA signature length")
    return out


def sign_es256(key_path, signing_input):
    proc = subprocess.run(
        ["openssl", "dgst", "-sha256", "-sign", str(key_path)],
        input=signing_input.encode("ascii"),
        capture_output=True,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError("openssl ES256 signing failed")
    return b64url(der_to_raw(proc.stdout))


class ASCError(Exception):
    def __init__(self, status, message):
        super().__init__(message)
        self.status = status


class Client:
    def __init__(self, key_id, issuer_id, key_path):
        self.key_id = key_id
        self.issuer_id = issuer_id
        self.key_path = Path(key_path).expanduser()
        if not self.key_path.is_file():
            raise SystemExit(f"testflight_distribute.py: API key missing at {self.key_path}")
        self.token = None
        self.token_exp = 0

    def jwt(self):
        now = int(time.time())
        if self.token and now < self.token_exp - 60:
            return self.token
        header = b64url(json.dumps({"alg": "ES256", "kid": self.key_id, "typ": "JWT"}, separators=(",", ":")).encode())
        payload = b64url(json.dumps({"iss": self.issuer_id, "iat": now, "exp": now + 600, "aud": "appstoreconnect-v1"}, separators=(",", ":")).encode())
        signing_input = f"{header}.{payload}"
        self.token = f"{signing_input}.{sign_es256(self.key_path, signing_input)}"
        self.token_exp = now + 600
        return self.token

    def request(self, method, path, params=None, body=None):
        # path may be an absolute next-link URL from a paginated response.
        url = path if path.startswith("https://") else API + path
        if params and not path.startswith("https://"):
            url += "?" + urllib.parse.urlencode(params)
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(url, data=data, method=method)
        req.add_header("Authorization", f"Bearer {self.jwt()}")
        req.add_header("Accept", "application/json")
        if data is not None:
            req.add_header("Content-Type", "application/json")
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                raw = resp.read().decode()
                return resp.status, (json.loads(raw) if raw.strip() else {})
        except urllib.error.HTTPError as err:
            raw = err.read().decode(errors="replace")
            detail = raw
            try:
                errors = json.loads(raw).get("errors", [])
                detail = "; ".join(str(e.get("detail") or e.get("title") or e.get("code", "")) for e in errors) or raw
            except (ValueError, AttributeError):
                pass
            raise ASCError(err.code, f"{method} {urllib.parse.urlparse(url).path} -> HTTP {err.code}: {detail[:500]}") from None

    def get_all(self, path, params=None):
        items, url, query = [], path, params
        while url:
            _, payload = self.request("GET", url, query)
            items.extend(payload.get("data") or [])
            url = (payload.get("links") or {}).get("next")
            query = None
        return items

    def get_one(self, path, params=None, optional=False):
        try:
            _, payload = self.request("GET", path, params)
        except ASCError as err:
            if optional and err.status == 404:
                return None
            raise
        return payload.get("data")

    def write(self, method, path, body=None, allow_conflict=False):
        try:
            status, payload = self.request(method, path, body=body)
            return status, payload
        except ASCError as err:
            if allow_conflict and err.status == 409:
                print(f"  ok (409 already applied): {err}")
                return 409, {}
            raise


def attrs(item):
    return (item or {}).get("attributes") or {}


def parse_bool(value):
    if value is None:
        return None
    return str(value).strip().lower() in ("1", "true", "yes")


def project_setting(name):
    try:
        text = (IOS / "project.yml").read_text()
    except OSError:
        return None
    match = re.search(rf"{re.escape(name)}:\s*(\S+)", text)
    return match.group(1).strip().strip('"') if match else None


def desired_encryption(arg_value):
    if arg_value is not None:
        return arg_value
    # Prefer the shipped app: exported IPA Info.plist, then project.yml (which writes it).
    for ipa in sorted(IOS.glob("build/export/*.ipa")):
        try:
            with zipfile.ZipFile(ipa) as zf:
                names = [n for n in zf.namelist() if n.endswith(".app/Info.plist")]
                if names:
                    plist = plistlib.loads(zf.read(names[0]))
                    if "ITSAppUsesNonExemptEncryption" in plist:
                        return bool(plist["ITSAppUsesNonExemptEncryption"])
        except (OSError, zipfile.BadZipFile, plistlib.InvalidFileException):
            continue
    return parse_bool(project_setting("INFOPLIST_KEY_ITSAppUsesNonExemptEncryption"))


def whats_new_text(arg_value):
    if arg_value:
        text = arg_value
    else:
        proc = subprocess.run(
            ["git", "-C", str(REPO), "log", "--pretty=%s", "-n", "15"],
            capture_output=True, text=True, check=False,
        )
        subjects = [line.strip() for line in proc.stdout.splitlines() if line.strip() and not line.startswith("Merge ")]
        text = "Bitte testen:\n" + "\n".join(f"- {s}" for s in subjects[:15]) if subjects else "Neue TestFlight-Version. Bitte die App einmal durchklicken."
    return text.strip()[:WHATS_NEW_MAX]


def find_app(client, bundle):
    apps = client.get_all("/apps", {"filter[bundleId]": bundle, "limit": 1, "fields[apps]": "name,bundleId"})
    if len(apps) != 1:
        raise SystemExit(f"testflight_distribute.py: expected 1 app for {bundle}, found {len(apps)}")
    return apps[0]


def annotate_marketing(build, included):
    # Build.attributes.version is the build number; the marketing version lives
    # on the related preReleaseVersion resource.
    rel = ((build.get("relationships") or {}).get("preReleaseVersion") or {}).get("data") or {}
    for item in included or []:
        if item.get("type") == "preReleaseVersions" and item.get("id") == rel.get("id"):
            build["_marketing"] = attrs(item).get("version")
            break
    return build


def build_label(build):
    return f"{build.get('_marketing') or '?'} ({attrs(build).get('version')})"


def find_build(client, app_id, args):
    params = {
        "filter[app]": app_id,
        "sort": "-uploadedDate",
        "limit": 10,
        "include": "preReleaseVersion",
        "fields[preReleaseVersions]": "version",
    }
    marketing = None
    if not args.latest:
        marketing = args.version or project_setting("MARKETING_VERSION")
        if not marketing or not args.build_number:
            raise SystemExit("testflight_distribute.py: --version/--build-number or --latest required")
        params["filter[preReleaseVersion.version]"] = marketing
        params["filter[version]"] = args.build_number
    # A fresh upload takes minutes to show up in /builds; wait for it within the same timeout
    # as processing. --latest and --dry-run look once.
    wait = not args.latest and not args.dry_run
    deadline = time.time() + args.timeout_minutes * 60
    while True:
        _, payload = client.request("GET", "/builds", params)
        builds = [annotate_marketing(b, payload.get("included")) for b in payload.get("data") or []]
        if builds or not wait or time.time() >= deadline:
            break
        print(f"  build {args.build_number} not listed yet; waiting {args.poll_seconds}s ...")
        time.sleep(args.poll_seconds)
    for build in builds:
        if marketing and not build.get("_marketing"):
            build["_marketing"] = marketing
    if not builds:
        raise SystemExit("testflight_distribute.py: build not found; was the upload processed?")
    return builds[0], builds


def refresh_build(client, build_id, previous=None):
    _, payload = client.request("GET", f"/builds/{build_id}", {"include": "preReleaseVersion", "fields[preReleaseVersions]": "version"})
    build = annotate_marketing(payload.get("data") or {}, payload.get("included"))
    if previous and previous.get("_marketing") and not build.get("_marketing"):
        build["_marketing"] = previous["_marketing"]
    return build


def poll_valid(client, build, args, dry_run):
    state = attrs(build).get("processingState")
    if state == "VALID":
        return build
    if dry_run:
        if state in ("INVALID", "FAILED"):
            print(f"would fail: processingState={state}")
        else:
            print(f"would wait until processingState=VALID (now {state}, timeout {args.timeout_minutes} min)")
        return build
    deadline = time.time() + args.timeout_minutes * 60
    while time.time() < deadline:
        if state in ("INVALID", "FAILED"):
            raise SystemExit(f"testflight_distribute.py: build processingState={state}")
        print(f"  processingState={state}; waiting {args.poll_seconds}s ...")
        time.sleep(args.poll_seconds)
        build = refresh_build(client, build["id"], build)
        state = attrs(build).get("processingState")
        if state == "VALID":
            return build
    raise SystemExit(f"testflight_distribute.py: timed out waiting for VALID (last state {state})")


def beta_detail(client, build_id):
    detail = client.get_one(f"/builds/{build_id}/buildBetaDetail", optional=True)
    return attrs(detail)


def submission(client, build_id):
    return client.get_one(f"/builds/{build_id}/betaAppReviewSubmission", optional=True)


def group_label(group):
    a = attrs(group)
    kind = "internal" if a.get("isInternalGroup") else "external"
    extra = ", all-builds" if a.get("hasAccessToAllBuilds") else ""
    extra += ", public-link" if a.get("publicLink") or a.get("publicLinkEnabled") else ""
    return f"{a.get('name')} ({kind}{extra})"


def member_group_ids(client, app_id, build_id, groups):
    # GET /builds/{id}/betaGroups is create/delete-only; membership is read via
    # the builds list filtered by beta group and build id.
    ids = set()
    for group in groups:
        found = client.get_all("/builds", {"filter[app]": app_id, "filter[betaGroups]": group["id"], "filter[id]": build_id, "limit": 1})
        if found:
            ids.add(group["id"])
    return ids


def print_list(client, app, latest, groups):
    print(f"app: {attrs(app).get('name')} ({attrs(app).get('bundleId')}) id={app['id']}")
    print("beta groups:")
    for group in groups:
        print(f"  - {group_label(group)} id={group['id']}")
    print("recent builds:")
    _, builds = latest
    for build in builds[:10]:
        print(f"  - {build_label(build)} {attrs(build).get('processingState')} uploaded={attrs(build).get('uploadedDate')} usesNonExemptEncryption={attrs(build).get('usesNonExemptEncryption')}")
    if builds:
        top = builds[0]
        member_ids = member_group_ids(client, app["id"], top["id"], groups)
        names = [attrs(g).get("name") for g in groups if g["id"] in member_ids]
        print(f"latest build {build_label(top)} in groups: {names or 'none'}")
        sub = submission(client, top["id"])
        print(f"latest build betaAppReviewSubmission: {attrs(sub).get('betaReviewState') or 'none'}" if sub else "latest build betaAppReviewSubmission: none")
        detail = beta_detail(client, top["id"])
        if detail:
            print(f"latest build betaDetail: internal={detail.get('internalBuildState') or detail.get('internalTestingState')} external={detail.get('externalBuildState') or detail.get('externalTestingState')}")


def distribute(client, app, build, args):
    dry = args.dry_run
    prefix = "dry-run: would " if dry else ""
    build = poll_valid(client, build, args, dry)
    a = attrs(build)
    print(f"build {build_label(build)} processingState={a.get('processingState')}")

    desired = desired_encryption(parse_bool(args.uses_non_exempt_encryption))
    if desired is None:
        print("encryption: no ITSAppUsesNonExemptEncryption found; skipping compliance step")
    elif a.get("usesNonExemptEncryption") == desired:
        print(f"encryption: usesNonExemptEncryption={desired} already set")
    elif dry:
        print(f"{prefix}set usesNonExemptEncryption={desired} (now {a.get('usesNonExemptEncryption')}) via PATCH /builds/{build['id']}")
    else:
        client.write("PATCH", f"/builds/{build['id']}", {"data": {"type": "builds", "id": build["id"], "attributes": {"usesNonExemptEncryption": desired}}}, allow_conflict=True)
        print(f"encryption: set usesNonExemptEncryption={desired}")

    text = whats_new_text(args.whats_new)
    localizations = client.get_all(f"/builds/{build['id']}/betaBuildLocalizations", {"limit": 10})
    existing = next((loc for loc in localizations if attrs(loc).get("locale") == args.locale), None)
    if existing and attrs(existing).get("whatsNew") == text:
        print(f"what-to-test ({args.locale}): already set")
    elif dry:
        verb = "update" if existing else "create"
        print(f"{prefix}{verb} betaBuildLocalization {args.locale}: {text.splitlines()[0][:120]}")
    elif existing:
        client.write("PATCH", f"/betaBuildLocalizations/{existing['id']}", {"data": {"type": "betaBuildLocalizations", "id": existing["id"], "attributes": {"whatsNew": text}}})
        print(f"what-to-test ({args.locale}): updated")
    else:
        client.write("POST", "/betaBuildLocalizations", {"data": {"type": "betaBuildLocalizations", "attributes": {"locale": args.locale, "whatsNew": text}, "relationships": {"build": {"data": {"type": "builds", "id": build["id"]}}}}})
        print(f"what-to-test ({args.locale}): created")

    groups = client.get_all(f"/apps/{app['id']}/betaGroups", {"limit": 200, "fields[betaGroups]": "name,isInternalGroup,hasAccessToAllBuilds,publicLink,publicLinkEnabled"})
    member_ids = member_group_ids(client, app["id"], build["id"], groups)
    targets, external_targets = [], []
    for group in groups:
        ga = attrs(group)
        if ga.get("isInternalGroup") and ga.get("hasAccessToAllBuilds"):
            print(f"group {group_label(group)}: skip (internal, access to all builds)")
            continue
        if not ga.get("isInternalGroup"):
            external_targets.append(group)
        if group["id"] in member_ids:
            print(f"group {group_label(group)}: already has build")
        else:
            targets.append(group)
    # The first build of a new version must be submitted for Beta App Review before App Store Connect
    # lets it join an external group (1.2, 2026-12-15: group add answered 404 until the submission existed).
    sub = submission(client, build["id"])
    if sub:
        print(f"beta review: already submitted (state={attrs(sub).get('betaReviewState')})")
    elif not external_targets:
        print("beta review: no external group found; skipping submission")
    elif dry:
        print(f"{prefix}submit betaAppReviewSubmission for build {build['id']}")
    else:
        client.write("POST", "/betaAppReviewSubmissions", {"data": {"type": "betaAppReviewSubmissions", "relationships": {"build": {"data": {"type": "builds", "id": build["id"]}}}}}, allow_conflict=True)
        print("beta review: submitted")

    if targets:
        names = ", ".join(attrs(g).get("name") for g in targets)
        if dry:
            print(f"{prefix}add build to beta groups: {names}")
        else:
            for g in targets:
                client.write("POST", f"/betaGroups/{g['id']}/relationships/builds", {"data": [{"type": "builds", "id": build["id"]}]}, allow_conflict=True)
            print(f"groups: added build to {names}")
    elif not dry:
        print("groups: no missing target groups")
    if dry:
        print("dry-run: no changes made")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version")
    parser.add_argument("--build-number")
    parser.add_argument("--latest", action="store_true", help="use most recently uploaded build")
    parser.add_argument("--whats-new")
    parser.add_argument("--locale", default="de-DE")
    parser.add_argument("--bundle-id", default=DEFAULT_BUNDLE)
    parser.add_argument("--uses-non-exempt-encryption", choices=["true", "false"], help="default: auto-detect from Info.plist/project.yml")
    parser.add_argument("--timeout-minutes", type=int, default=30)
    parser.add_argument("--poll-seconds", type=int, default=30)
    parser.add_argument("--dry-run", action="store_true", help="GETs only; print what would happen")
    parser.add_argument("--list", action="store_true", help="GETs only; list groups and recent builds")
    parser.add_argument("--key-id", default=os.environ.get("ASC_KEY_ID", "C2FCS895DA"))
    parser.add_argument("--issuer-id", default=os.environ.get("ASC_ISSUER_ID", "c0544bd8-b655-4173-91f7-d933e1fbdba8"))
    parser.add_argument("--key-path", default=os.environ.get("ASC_KEY_PATH") or str(Path.home() / ".appstoreconnect/private_keys/AuthKey_C2FCS895DA.p8"))
    args = parser.parse_args()
    if args.list and not (args.latest or args.build_number):
        args.latest = True
    client = Client(args.key_id, args.issuer_id, args.key_path)
    try:
        app = find_app(client, args.bundle_id)
        build, builds = find_build(client, app["id"], args)
        if args.list:
            groups = client.get_all(f"/apps/{app['id']}/betaGroups", {"limit": 200, "fields[betaGroups]": "name,isInternalGroup,hasAccessToAllBuilds,publicLink,publicLinkEnabled,createdDate"})
            print_list(client, app, (build, builds), groups)
            return 0
        distribute(client, app, build, args)
        return 0
    except ASCError as err:
        print(f"testflight_distribute.py: {err}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
