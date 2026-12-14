#!/usr/bin/env bash
# Reproducibility check for the foss channel (docs/android/release.md).
#
# Builds :app:assembleFossRelease twice from clean, with no build cache and with the
# signing environment unset, then compares the two unsigned APKs byte-for-byte.
# The second build runs from a copy of the tree at a different absolute path with a
# fresh GRADLE_USER_HOME, so path and daemon/cache state cannot leak into the result.
# F-Droid publishes our signed foss APK only when its own source build reproduces
# the unsigned bytes (it copies our signature onto its build with apksigcopier),
# so any difference here becomes a difference F-Droid cannot publish.
#
# Honest limit: this proves same-toolchain reproducibility (path/cache independent),
# not cross-machine equality with F-Droid's build server (different JDK/OS/SDK).
# CI runs the same script on Linux (see .github/workflows/android-foss-reproducible.yml); a macOS vs
# Linux difference would surface as different hashes for the same commit.
#
# Requires: JDK 21 (JAVA_HOME or a discoverable toolchain) and ANDROID_HOME.
# Signing variables are deliberately unset: this compares unsigned APKs.
set -euo pipefail

cd "$(dirname "$0")/.."
checkout="$PWD"

unset MAKARRA_KEYSTORE_PATH MAKARRA_KEYSTORE_PASSWORD MAKARRA_KEY_ALIAS MAKARRA_KEY_PASSWORD
export SOURCE_DATE_EPOCH="${SOURCE_DATE_EPOCH:-1704067200}"

APK="app/build/outputs/apk/foss/release/app-foss-release-unsigned.apk"
workdir="$(mktemp -d)"
trap 'rm -rf "$workdir" 2>/dev/null || true' EXIT

run_build() {
    local dir="$1" gradle_home="$2" out="$3"
    echo "--- build in $dir (clean, no build cache, GRADLE_USER_HOME=$gradle_home)"
    (cd "$dir" && GRADLE_USER_HOME="$gradle_home" ./gradlew clean :app:assembleFossRelease \
        --no-build-cache --console=plain -q)
    cp "$dir/$APK" "$out"
}

run_build "$checkout" "$workdir/gradle-home-1" "$workdir/foss-1.apk"

copy="$workdir/checkout-copy"
mkdir -p "$copy"
cp -a "$checkout"/. "$copy"/
find "$copy" -type d -name build -prune -exec rm -rf {} + 2>/dev/null || true
find "$copy" -type d -name .gradle -prune -exec rm -rf {} + 2>/dev/null || true
rm -rf "$copy/.git" "$copy/node_modules"

run_build "$copy" "$workdir/gradle-home-2" "$workdir/foss-2.apk"

hashes="$(shasum -a 256 "$workdir/foss-1.apk" "$workdir/foss-2.apk" | awk '{print $1}' | sort -u | wc -l | tr -d ' ')"
if [ "$hashes" = "1" ]; then
    shasum -a 256 "$workdir/foss-1.apk" "$workdir/foss-2.apk"
    echo "OK: both foss release APKs are byte-for-byte identical"
    exit 0
fi

echo "FAIL: foss release APKs differ between builds" >&2
python3 - "$workdir/foss-1.apk" "$workdir/foss-2.apk" <<'PY' >&2
import hashlib
import sys
import zipfile

def entries(path):
    with zipfile.ZipFile(path) as zf:
        return {name: hashlib.sha256(zf.read(name)).hexdigest() for name in zf.namelist()}

one, two = entries(sys.argv[1]), entries(sys.argv[2])
for name in sorted(set(one) | set(two)):
    if one.get(name) != two.get(name):
        print(f"  differs: {name}")
PY
exit 1
