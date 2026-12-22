#!/usr/bin/env bash
# Live Android Maestro regression against a local Wrangler Worker with local D1 only.
# Never production, never remote, never a secret on the command line. Details: docs/android/maestro.md.
set -euo pipefail

script_dir="$(cd "$(dirname "$0")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"
android_dir="$repo_root/android"
expected_id="dev.stammkneipe.makarra.maestro.live"
expected_activity="dev.stammkneipe.makarra.maestro.live.MaestroLiveActivity"
maestro_version="2.14.0"
maestro_sha256="8ec4d45b57d8fe1cabac5063fba93fe8badd1b0768a01918be2c192b28b96500"
port="${MAKARRA_MAESTRO_LIVE_PORT:-8787}"
state_dir="${MAKARRA_MAESTRO_LIVE_STATE:-$repo_root/.wrangler/state}"
apk="${MAKARRA_MAESTRO_LIVE_APK:-$android_dir/app/build/outputs/apk/foss/maestroLive/app-foss-maestroLive.apk}"
flows_dir="${MAKARRA_MAESTRO_LIVE_FLOWS:-$android_dir/maestro/live}"
maestro_cache="${MAESTRO_CACHE_DIR:-${TMPDIR:-/tmp}/makarra-maestro-2.14.0}"
artifacts="${MAKARRA_MAESTRO_LIVE_ARTIFACTS:-$android_dir/build/maestro-live/$(date +%Y%m%d-%H%M%S)}"
wrangler_pid=""
live_config=""
reversed=0
serial=""
adb_bin=""

fail() {
    printf 'maestro-live: Fehler: %s\n' "$*" >&2
    exit 1
}

cleanup() {
    status=$?
    set +e
    if [ "$reversed" = "1" ] && [ -n "$serial" ] && [ -n "$adb_bin" ]; then
        "$adb_bin" -s "$serial" reverse --remove "tcp:$port" >/dev/null 2>&1
    fi
    if [ -n "$wrangler_pid" ]; then
        kill "$wrangler_pid" >/dev/null 2>&1
        wait "$wrangler_pid" >/dev/null 2>&1
    fi
    exit "$status"
}
trap cleanup EXIT INT TERM

guard_wrangler() {
    node "$repo_root/scripts/maestro-live-guard.mjs" --config "$repo_root/wrangler.jsonc" -- "$@"
}

wrangler_local() {
    guard_wrangler "$@"
    (cd "$repo_root" && pnpm exec wrangler "$@")
}

case "${1:-}" in
    -h|--help)
        cat <<'EOF'
Android-Maestro-Live gegen einen echten lokalen Worker (lokale D1, nie remote).

Aufruf:
  mise run android-maestro-live
  mise run android-maestro-live -- --help

Ablauf:
  1. baut immer :app:assembleFossMaestroLive (bricht bei Build-Fehler ab, kein stale APK)
  2. prüft fail-closed, dass wrangler.jsonc und alle Aufrufe lokal bleiben (--local, kein --remote)
  3. wendet alle Migrationen auf die lokale D1 unter <worktree>/.wrangler/state an
  4. seedet deterministischen Testnutzer, ft_-Token und einen Plan für heute in lokale D1
  5. startet wrangler dev auf 127.0.0.1:<port> und wartet auf /api/health
  6. richtet adb reverse tcp:<port> tcp:<port> für das eine Gerät ein (Abbau im trap)
  7. installiert die Live-Test-APK dev.stammkneipe.makarra.maestro.live und fährt Maestro lokal
  8. prüft die Ergebnisse direkt über die lokale Worker-API
  9. stoppt wrangler, entfernt adb reverse, Artefakte unter android/build/maestro-live/<ts>/

Umgebungsvariablen:
  MAKARRA_MAESTRO_LIVE_PORT       lokaler Port (Standard 8787)
  MAKARRA_MAESTRO_LIVE_STATE      lokales D1-Verzeichnis (Standard <worktree>/.wrangler/state)
  MAKARRA_MAESTRO_LIVE_APK        abweichender APK-Pfad (Build läuft trotzdem)
  MAKARRA_MAESTRO_LIVE_FLOWS      abweichender Flow-Ordner (Standard android/maestro/live)
  MAKARRA_MAESTRO_LIVE_ARTIFACTS  abweichender Artefaktordner
  MAESTRO_BIN, MAESTRO_CACHE_DIR, ADB, AAPT2 wie bei android-maestro
EOF
        exit 0
        ;;
esac
if [ "${1:-}" = "--" ]; then
    shift
fi
[ "$#" -eq 0 ] || fail "Unbekannte Argumente: $* (nur --help)."

case "$port" in
    ''|*[!0-9]*) fail "Ungültiger Port: '$port'." ;;
esac
[ "$port" -ge 1 ] && [ "$port" -le 65535 ] || fail "Ungültiger Port: '$port'."

if [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Library/Android/sdk" ]; then
    export ANDROID_HOME="$HOME/Library/Android/sdk"
fi

java_is_21() {
    [ -n "${1:-}" ] && [ -x "$1/bin/java" ] && "$1/bin/java" -version 2>&1 | head -n 1 | grep -q '"21\.'
}
if ! java_is_21 "${JAVA_HOME:-}"; then
    for candidate in "$HOME/.local/share/mise/installs/java"/temurin-21* "$HOME/.local/share/mise/installs/java"/*21* "/Applications/Android Studio.app/Contents/jbr/Contents/Home"; do
        if java_is_21 "$candidate"; then
            export JAVA_HOME="$candidate"
            break
        fi
    done
fi
if ! java_is_21 "${JAVA_HOME:-}"; then
    fail "JDK 21 nicht gefunden. JAVA_HOME auf JDK 21 setzen (z. B. mise where java@temurin-21)."
fi

printf 'maestro-live: baue :app:assembleFossMaestroLive\n'
if ! (cd "$android_dir" && ./gradlew --console=plain -q :app:assembleFossMaestroLive); then
    fail "Build der Live-Test-APK (:app:assembleFossMaestroLive) fehlgeschlagen; kein Gerät berührt."
fi
[ -f "$apk" ] || fail "Live-Test-APK fehlt nach Build: $apk"
[ -d "$flows_dir" ] || fail "Flow-Ordner fehlt: $flows_dir"
flows=()
while IFS= read -r flow; do
    [ -n "$flow" ] && flows+=("$flow")
done < <(find "$flows_dir" -maxdepth 1 -type f -name '*.yaml' | sort)
[ "${#flows[@]}" -gt 0 ] || fail "Keine Maestro-Flows unter $flows_dir gefunden."

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
adb_bin="${ADB:-$sdk/platform-tools/adb}"
aapt2_bin="${AAPT2:-}"
if [ -z "$aapt2_bin" ]; then
    if [ -x "$sdk/build-tools/36.0.0/aapt2" ]; then
        aapt2_bin="$sdk/build-tools/36.0.0/aapt2"
    else
        aapt2_bin="$(find "$sdk/build-tools" -maxdepth 2 -type f -name aapt2 2>/dev/null | sort -V | tail -n 1 || true)"
    fi
fi
[ -x "$adb_bin" ] || fail "adb nicht gefunden oder nicht ausführbar: $adb_bin (ANDROID_HOME/ADB prüfen)."
[ -x "$aapt2_bin" ] || fail "aapt2 nicht gefunden oder nicht ausführbar: ${aapt2_bin:-<leer>} (Android SDK build-tools 36.0.0 prüfen)."

badging="$("$aapt2_bin" dump badging "$apk" 2>&1)" || fail "APK nicht lesbar: $apk"
package_id="$(printf '%s\n' "$badging" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n 1)"
[ "$package_id" = "$expected_id" ] || fail "Falsche App-ID in $apk: '$package_id', erwartet '$expected_id'. Nichts installiert."
launch_activity="$(printf '%s\n' "$badging" | sed -n "s/^launchable-activity: name='\([^']*\)'.*/\1/p" | head -n 1)"
[ "$launch_activity" = "$expected_activity" ] || fail "Falsche Launcher-Activity in $apk: '$launch_activity', erwartet '$expected_activity'. Nichts installiert."
permissions="$("$aapt2_bin" dump permissions "$apk" 2>&1)" || fail "Berechtigungen nicht lesbar: $apk"
case "$permissions" in
    *android.permission.INTERNET*) ;;
    *) fail "Live-Test-APK hat kein INTERNET: $apk" ;;
esac
case "$permissions" in
    *android.permission.health.*|*android.permission.SCHEDULE_EXACT_ALARM*|*android.permission.RECEIVE_BOOT_COMPLETED*|*android.permission.FOREGROUND_SERVICE*)
        fail "Live-Test-APK enthält Health-/Alarm-Berechtigungen: $apk"
        ;;
esac

set +e
devices_out="$("$adb_bin" devices -l 2>&1)"
devices_status=$?
set -e
[ "$devices_status" -eq 0 ] || fail "adb devices fehlgeschlagen: $devices_out"
serials=()
while IFS= read -r serial; do
    [ -n "$serial" ] && serials+=("$serial")
done < <(printf '%s\n' "$devices_out" | awk '$2 == "device" { print $1 }')
if [ "${#serials[@]}" -eq 0 ]; then
    printf '%s\n' "$devices_out" >&2
    fail "Kein nutzbares Android-Gerät im Zustand 'device' verbunden. Nichts installiert."
fi
if [ "${#serials[@]}" -gt 1 ]; then
    printf 'Gefundene Geräte: %s\n' "${serials[*]}" >&2
    fail "Mehrdeutige Geräteauswahl (${#serials[@]} Geräte). Genau ein Gerät verbinden; nichts installiert."
fi
serial="${serials[0]}"

if [ -n "${MAESTRO_BIN:-}" ]; then
    maestro="$MAESTRO_BIN"
    [ -x "$maestro" ] || fail "MAESTRO_BIN nicht ausführbar: $maestro"
else
    maestro="$maestro_cache/maestro/bin/maestro"
    if [ ! -x "$maestro" ]; then
        mkdir -p "$maestro_cache"
        maestro_zip="$maestro_cache/maestro.zip"
        if [ ! -f "$maestro_zip" ]; then
            printf 'maestro-live: Maestro %s fehlt; lade die gepinnte offizielle Distribution lokal nach %s\n' "$maestro_version" "$maestro_cache"
            tmp_zip="$maestro_zip.part.$$"
            if ! curl -fsSL --retry 2 -o "$tmp_zip" "https://github.com/mobile-dev-inc/Maestro/releases/download/cli-$maestro_version/maestro.zip"; then
                rm -f "$tmp_zip"
                fail "Download von Maestro $maestro_version fehlgeschlagen."
            fi
            mv "$tmp_zip" "$maestro_zip"
        fi
        actual_sha="$(shasum -a 256 "$maestro_zip" | awk '{ print $1 }')"
        if [ "$actual_sha" != "$maestro_sha256" ]; then
            rm -f "$maestro_zip"
            fail "SHA-256 von Maestro $maestro_version falsch: $actual_sha"
        fi
        unzip -q "$maestro_zip" -d "$maestro_cache"
    fi
    [ -x "$maestro" ] || fail "Maestro-Binary fehlt nach Einrichtung: $maestro"
fi

mkdir -p "$artifacts"
printf 'maestro-live: lokaler Worker, Port %s, D1 %s\n' "$port" "$state_dir"
wrangler_local d1 migrations apply makarra --local --persist-to "$state_dir" --force >"$artifacts/migrations.log" 2>&1 || {
    tail -n 40 "$artifacts/migrations.log" >&2 || true
    fail "Lokale D1-Migrationen fehlgeschlagen."
}
node "$repo_root/scripts/seed-maestro-live.mjs" --persist-to "$state_dir" >"$artifacts/seed.log" 2>&1 || {
    tail -n 40 "$artifacts/seed.log" >&2 || true
    fail "Lokales Seeding fehlgeschlagen."
}

live_config="$artifacts/wrangler.live.jsonc"
node "$repo_root/scripts/maestro-live-local-config.mjs" --config "$repo_root/wrangler.jsonc" --out "$live_config" || {
    fail "Lokale Wrangler-Konfiguration konnte nicht erzeugt werden."
}
node "$repo_root/scripts/maestro-live-guard.mjs" --config "$live_config" -- dev --local --ip 127.0.0.1 --port "$port" --inspector-port "$((port + 100))" --persist-to "$state_dir" --log-level log
(
    cd "$repo_root"
    exec pnpm exec wrangler dev --local --config "$live_config" --ip 127.0.0.1 --port "$port" --inspector-port "$((port + 100))" --persist-to "$state_dir" --log-level log
) >"$artifacts/wrangler.log" 2>&1 &
wrangler_pid=$!

if ! node "$repo_root/scripts/verify-maestro-live.mjs" --wait --base-url "http://127.0.0.1:$port" >"$artifacts/ready.log" 2>&1; then
    tail -n 60 "$artifacts/wrangler.log" >&2 || true
    fail "Lokaler Worker wurde nicht bereit."
fi
printf 'maestro-live: Worker bereit auf http://127.0.0.1:%s\n' "$port"

"$adb_bin" -s "$serial" reverse "tcp:$port" "tcp:$port"
reversed=1

printf 'maestro-live: Gerät %s, Test-App %s, %s Flow(s), Maestro %s\n' "$serial" "$package_id" "${#flows[@]}" "$maestro_version"
install_out="$("$adb_bin" -s "$serial" install -r "$apk" 2>&1)" || {
    printf '%s\n' "$install_out" >&2
    fail "Installation der Live-Test-APK fehlgeschlagen; die Produktions-App wurde nicht berührt."
}
case "$install_out" in
    *Success*) ;;
    *)
        printf '%s\n' "$install_out" >&2
        fail "Installation der Live-Test-APK nicht bestätigt; die Produktions-App wurde nicht berührt."
        ;;
esac

export MAESTRO_CLI_NO_ANALYTICS=1
set +e
"$maestro" --no-ansi --device "$serial" test \
    --env="PORT=$port" \
    --debug-output "$artifacts/debug" \
    --test-output-dir "$artifacts/test" \
    --format JUNIT \
    --output "$artifacts/junit.xml" \
    "${flows[@]}"
status=$?
set -e
if [ "$status" -ne 0 ]; then
    if grep -q "Device server died" "$artifacts/junit.xml" 2>/dev/null || grep -q "Device server died" "$artifacts/debug/.maestro"/tests/*/maestro.log 2>/dev/null; then
        printf 'maestro-live: Fehler: Maestro-Geräteserver ist gestorben (deviceInfo/UNAVAILABLE); kein Flow ist gelaufen. ADB/Gerät neu starten (adb kill-server, Gerät neu verbinden) und erneut versuchen. Artefakte: %s\n' "$artifacts" >&2
    else
        printf 'maestro-live: rot (Exit %s). Lokale Screenshots/Logs: %s\n' "$status" "$artifacts" >&2
    fi
    exit "$status"
fi
node "$repo_root/scripts/verify-maestro-live.mjs" --base-url "http://127.0.0.1:$port" 2>&1 | tee "$artifacts/verify.log" || {
    fail "API-Prüfung nach den Flows fehlgeschlagen."
}
printf 'maestro-live: grün. Lokale Artefakte: %s\n' "$artifacts"