#!/usr/bin/env bash
# Prüft die Fail-closed-Zweige des lokalen Maestro-Runners ohne echtes Gerät.
set -euo pipefail

script_dir="$(cd "$(dirname "$0")" && pwd)"
runner="$script_dir/maestro_local.sh"
tmp="$(mktemp -d "${TMPDIR:-/tmp}/makarra-maestro-runner.XXXXXX")"
trap 'rm -rf "$tmp"' EXIT

export TMPDIR="$tmp"
export JAVA_HOME="$tmp/jdk"
mkdir -p "$JAVA_HOME/bin"
printf '#!/bin/sh\necho "openjdk version \\"21.0.1\\""\n' > "$JAVA_HOME/bin/java"
chmod +x "$JAVA_HOME/bin/java"
apk="$tmp/fake.apk"
: > "$apk"
id_file="$tmp/package-id"
devices_file="$tmp/devices"
adb_log="$tmp/adb.log"
maestro_log="$tmp/maestro.log"

cat > "$tmp/aapt2" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
printf "package: name='%s' versionCode='1' versionName='1'\n" "$(cat "$FAKE_ID_FILE")"
printf "launchable-activity: name='dev.stammkneipe.makarra.maestro.MaestroActivity' label='' icon=''\n"
EOF
cat > "$tmp/adb" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "$FAKE_ADB_LOG"
if [ "${1:-}" = "devices" ]; then
    cat "$FAKE_DEVICES_FILE"
    exit 0
fi
if [ "${1:-}" = "-s" ] && [ "${3:-}" = "install" ]; then
    printf 'Success\n'
    exit 0
fi
printf 'unerwarteter adb-Aufruf: %s\n' "$*" >&2
exit 9
EOF
cat > "$tmp/maestro" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" > "$FAKE_MAESTRO_LOG"
exit "${FAKE_MAESTRO_EXIT:-0}"
EOF
chmod +x "$tmp/aapt2" "$tmp/adb" "$tmp/maestro"

export FAKE_ID_FILE="$id_file"
export FAKE_DEVICES_FILE="$devices_file"
export FAKE_ADB_LOG="$adb_log"
export FAKE_MAESTRO_LOG="$maestro_log"
export MAKARRA_MAESTRO_APK="$apk"
export MAKARRA_MAESTRO_ARTIFACTS="$tmp/artifacts"
export MAKARRA_PIXEL_SERIAL=PIXEL6TEST
export MAESTRO_BIN="$tmp/maestro"
export ADB="$tmp/adb"
export AAPT2="$tmp/aapt2"

run_expect_fail() {
    local name="$1"
    local pattern="$2"
    local err="$tmp/$name.err"
    : > "$adb_log"
    if MAKARRA_MAESTRO_ARTIFACTS="$tmp/artifacts-$name" "$runner" >"$tmp/$name.out" 2>"$err"; then
        printf 'FAIL %s: Runner war grün\n' "$name" >&2
        exit 1
    fi
    if ! grep -q "$pattern" "$err"; then
        printf 'FAIL %s: erwartete Meldung fehlt: %s\n' "$name" "$pattern" >&2
        cat "$err" >&2
        exit 1
    fi
    if grep -q ' install ' "$adb_log"; then
        printf 'FAIL %s: Runner hat trotz Fehler installiert\n' "$name" >&2
        cat "$adb_log" >&2
        exit 1
    fi
    printf 'ok   %s\n' "$name"
}

# 1. Falsche App-ID (Produktion statt Test-APK) muss vor jedem adb-Aufruf abbrechen.
printf '%s' 'dev.stammkneipe.makarra' > "$id_file"
: > "$devices_file"
run_expect_fail wrong-id "Falsche App-ID"
if [ -s "$adb_log" ]; then
    printf 'FAIL wrong-id: adb wurde vor der APK-Prüfung aufgerufen\n' >&2
    exit 1
fi

# 2. Kein Gerät.
printf '%s' 'dev.stammkneipe.makarra.maestro' > "$id_file"
printf 'List of devices attached\n\n' > "$devices_file"
run_expect_fail missing-device "Kein nutzbares Android-Gerät"

# 3. Nur nicht autorisiertes Gerät zählt als fehlend.
printf 'List of devices attached\nPIXEL6UNAUTH\tunauthorized usb:1-1 transport_id:1\n' > "$devices_file"
run_expect_fail unauthorized-device "Kein nutzbares Android-Gerät"

# 4. Mehrere Geräte sind mehrdeutig.
printf 'List of devices attached\nPIXEL6A\tdevice product:a model:Pixel_6 device:a transport_id:1\nPIXEL6B\tdevice product:b model:Pixel_6 device:b transport_id:2\n' > "$devices_file"
run_expect_fail ambiguous-device "Mehrdeutige Geräteauswahl"

# 4b. Unbekannter Bereich bricht vor jedem adb-Aufruf ab.
: > "$adb_log"
if MAKARRA_MAESTRO_ARTIFACTS="$tmp/artifacts-missing-area" "$runner" -- missing-area >"$tmp/missing-area.out" 2>"$tmp/missing-area.err"; then
    printf 'FAIL missing-area: Runner war grün
' >&2
    exit 1
fi
grep -q "Bereich fehlt" "$tmp/missing-area.err" || { printf 'FAIL missing-area: Meldung fehlt
' >&2; cat "$tmp/missing-area.err" >&2; exit 1; }
if [ -s "$adb_log" ]; then
    printf 'FAIL missing-area: adb wurde vor der Bereichsprüfung aufgerufen
' >&2
    exit 1
fi
printf 'ok   missing-area
'

# Fail closed on a different physical phone, even when it is the only one.
printf 'List of devices attached\nOTHER\tdevice model:Pixel_6 device:oriole transport_id:1\n' > "$devices_file"
run_expect_fail wrong-serial "MAKARRA_PIXEL_SERIAL"
printf 'List of devices attached\nPIXEL6TEST\tdevice model:Pixel_7 device:panther transport_id:1\n' > "$devices_file"
run_expect_fail wrong-model "Pixel 6"
printf 'List of devices attached\nPIXEL6TEST\tdevice model:Pixel_6 device:oriole transport_id:1\n' > "$devices_file"
MAKARRA_PIXEL_SERIAL="" run_expect_fail missing-serial "MAKARRA_PIXEL_SERIAL"

# Lock the same private path as the real runner. A second run cannot install.
(
    fail() { printf '%s\n' "$*" >&2; exit 1; }
    source "$script_dir/maestro_device.sh"
    lock_maestro
    run_expect_fail busy "Maestro-Sperre"
)

# 5. Ein Gerät: installiert nur die Test-APK und ruft Maestro lokal mit dem Flow-Ordner auf.
printf 'List of devices attached\nPIXEL6TEST\tdevice product:oriole model:Pixel_6 device:oriole transport_id:1\n' > "$devices_file"
: > "$adb_log"
: > "$maestro_log"
if ! "$runner" >"$tmp/happy.out" 2>"$tmp/happy.err"; then
    printf 'FAIL happy-path: Runner rot\n' >&2
    cat "$tmp/happy.out" "$tmp/happy.err" >&2
    exit 1
fi
grep -q -- '-s PIXEL6TEST install -r ' "$adb_log" || { printf 'FAIL happy-path: Test-APK nicht installiert\n' >&2; cat "$adb_log" >&2; exit 1; }
grep -q -- '--device PIXEL6TEST' "$maestro_log" || { printf 'FAIL happy-path: Gerät nicht an Maestro übergeben\n' >&2; cat "$maestro_log" >&2; exit 1; }
grep -q '01-live-set-reps-weight.yaml' "$maestro_log" || { printf 'FAIL happy-path: Flow 1 fehlt\n' >&2; cat "$maestro_log" >&2; exit 1; }
grep -q '02-set-entry-guards.yaml' "$maestro_log" || { printf 'FAIL happy-path: Flow 2 fehlt\n' >&2; cat "$maestro_log" >&2; exit 1; }
if grep -qE 'dev\.stammkneipe\.makarra([^.]|$)' "$adb_log" "$maestro_log"; then
    printf 'FAIL happy-path: Produktions-App-ID in Aufruf gefunden\n' >&2
    exit 1
fi
printf 'ok   happy-path\n'
# 6. Teilmenge: -- <area> übergibt nur Bereichs-Flows, nie Subflows oder Szenen.
: > "$adb_log"
: > "$maestro_log"
if ! "$runner" -- live-set-entry >"$tmp/subset.out" 2>"$tmp/subset.err"; then
    printf 'FAIL subset: Runner rot
' >&2
    cat "$tmp/subset.out" "$tmp/subset.err" >&2
    exit 1
fi
grep -q '01-live-set-reps-weight.yaml' "$maestro_log" || { printf 'FAIL subset: Flow 1 fehlt
' >&2; exit 1; }
grep -q '02-set-entry-guards.yaml' "$maestro_log" || { printf 'FAIL subset: Flow 2 fehlt
' >&2; exit 1; }
if grep -qE 'subflows/|scene\.json' "$maestro_log"; then
    printf 'FAIL subset: Subflow oder Szene wurde als Flow übergeben
' >&2
    cat "$maestro_log" >&2
    exit 1
fi
printf 'ok   subset
'
