#!/usr/bin/env bash
# Reproducibility check for the foss channel (docs/android/release.md).
#
# Builds :app:assembleFossRelease twice from clean, with no build cache and with the
# signing environment unset, then compares the two unsigned APKs byte-for-byte.
# F-Droid publishes our signed foss APK only when its own source build reproduces
# the unsigned bytes (it copies our signature onto its build with apksigcopier),
# so any difference here becomes a difference F-Droid cannot publish.
#
# Requires: JDK 21 (JAVA_HOME or a discoverable toolchain) and ANDROID_HOME.
# Signing variables are deliberately unset: this compares unsigned APKs.
set -euo pipefail

cd "$(dirname "$0")/.."

unset MAKARRA_KEYSTORE_PATH MAKARRA_KEYSTORE_PASSWORD MAKARRA_KEY_ALIAS MAKARRA_KEY_PASSWORD

APK="app/build/outputs/apk/foss/release/app-foss-release-unsigned.apk"
workdir="$(mktemp -d)"
trap 'rm -rf "$workdir"' EXIT

for run in 1 2; do
    echo "--- build $run (clean, no build cache)"
    ./gradlew clean :app:assembleFossRelease --no-build-cache --console=plain -q
    cp "$APK" "$workdir/foss-$run.apk"
done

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
