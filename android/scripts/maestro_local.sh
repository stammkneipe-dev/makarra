#!/usr/bin/env bash
# Lokale Android-Maestro-Regression auf genau einem verbundenen Gerät.
# Keine Cloud, keine CI, keine globale Installation; Einzelheiten: docs/android/maestro.md.
set -euo pipefail

script_dir="$(cd "$(dirname "$0")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"
android_dir="$repo_root/android"
expected_id="dev.stammkneipe.makarra.maestro"
expected_activity="dev.stammkneipe.makarra.maestro.MaestroActivity"
maestro_version="2.14.0"
maestro_sha256="8ec4d45b57d8fe1cabac5063fba93fe8badd1b0768a01918be2c192b28b96500"

apk="${MAKARRA_MAESTRO_APK:-$android_dir/app/build/outputs/apk/foss/maestro/app-foss-maestro.apk}"
flows_dir="${MAKARRA_MAESTRO_FLOWS:-$android_dir/maestro/flows}"
maestro_cache="${MAESTRO_CACHE_DIR:-${TMPDIR:-/tmp}/makarra-maestro-2.14.0}"
artifacts="${MAKARRA_MAESTRO_ARTIFACTS:-$android_dir/build/maestro/$(date +%Y%m%d-%H%M%S)}"

fail() {
    printf 'maestro: Fehler: %s\n' "$*" >&2
    exit 1
}

case "${1:-}" in
    -h|--help)
        cat <<'EOF'
Lokale Android-Maestro-Regression (nur ein verbundenes Testgerät, keine Cloud).

Aufruf:
  mise run android-maestro                 # alle Bereiche unter android/maestro/flows/<area>/
  mise run android-maestro -- live-set-entry   # nur ein Bereich
  mise run android-maestro -- -- <area>        # ebenso mit explizitem Trenner
  mise run android-maestro -- --help

Ablauf des Tasks:
  1. baut :app:assembleFossMaestro (isolierte Test-APK, App-ID dev.stammkneipe.makarra.maestro)
  2. prüft die App-ID/Launcher-Activity der APK und genau ein Gerät im Zustand "device"
  3. installiert nur die Test-APK und startet Maestro ausschließlich lokal
  4. legt Fehler-Screenshots/Logs unter android/build/maestro/<zeitstempel>/ ab

Szenen: android/maestro/flows/<area>/scene.json wird als Asset <area>/scene.json gebündelt;
der gemeinsame Subflow android/maestro/subflows/launch.yaml übergibt scene=<area> als Intent-Extra.
Weitere Bereiche: einen Ordner mit scene.json + Flow-YAML anlegen; keine Kotlin-Änderung nötig.

Umgebungsvariablen:
  MAKARRA_MAESTRO_APK       anderer APK-Pfad (muss die Test-App-ID haben)
  MAKARRA_MAESTRO_FLOWS     anderer Flow-Ordner
  MAKARRA_MAESTRO_ARTIFACTS anderer lokaler Ausgabeordner
  MAKARRA_MAESTRO_SKIP_BUILD=1  Gradle-Build im Task überspringen
  MAESTRO_BIN               vorhandenes Maestro-Binary statt Download nutzen
  MAESTRO_CACHE_DIR         Cache für die gepinnte Maestro-Distribution
  ADB, AAPT2                abweichende adb-/aapt2-Pfade

Die Produktions-App dev.stammkneipe.makarra wird weder installiert, gestartet
noch verändert. Maestro nutzt für ASCII-Ziffern/Komma/Backspace Hardware-
Key-Events und nicht Gboard; siehe docs/android/maestro.md.
EOF
        exit 0
        ;;
esac

if [ "${1:-}" = "--" ]; then
    shift
fi
areas=()
for area in "$@"; do
    [ -n "$area" ] && areas+=("$area")
done
if [ "${#areas[@]}" -gt 0 ]; then
    for area in "${areas[@]}"; do
        case "$area" in
            *[!A-Za-z0-9_-]*) fail "Ungültiger Bereich: '$area' (nur Buchstaben, Ziffern, _ und -)." ;;
        esac
        [ -d "$flows_dir/$area" ] || fail "Bereich fehlt: $flows_dir/$area"
    done
fi

[ -f "$apk" ] || fail "Test-APK fehlt: $apk. Zuerst 'mise run android-maestro' oder 'cd android && ./gradlew :app:assembleFossMaestro' ausführen."
[ -d "$flows_dir" ] || fail "Flow-Ordner fehlt: $flows_dir"
flows=()
if [ "${#areas[@]}" -gt 0 ]; then
    for area in "${areas[@]}"; do
        while IFS= read -r flow; do
            [ -n "$flow" ] && flows+=("$flow")
        done < <(find "$flows_dir/$area" -maxdepth 1 -type f -name '*.yaml' | sort)
    done
else
    while IFS= read -r flow; do
        [ -n "$flow" ] && flows+=("$flow")
    done < <(find "$flows_dir" -mindepth 2 -maxdepth 2 -type f -name '*.yaml' | sort)
fi
[ "${#flows[@]}" -gt 0 ] || fail "Keine Maestro-Flows unter $flows_dir/<area>/ gefunden."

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
[ -n "$package_id" ] || fail "App-ID der APK nicht lesbar: $apk"
if [ "$package_id" != "$expected_id" ]; then
    fail "Falsche App-ID in $apk: '$package_id', erwartet '$expected_id'. Nichts installiert."
fi
launch_activity="$(printf '%s\n' "$badging" | sed -n "s/^launchable-activity: name='\([^']*\)'.*/\1/p" | head -n 1)"
if [ "$launch_activity" != "$expected_activity" ]; then
    fail "Falsche Launcher-Activity in $apk: '$launch_activity', erwartet '$expected_activity'. Nichts installiert."
fi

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
            printf 'maestro: Maestro %s fehlt; lade die gepinnte offizielle Distribution lokal nach %s\n' "$maestro_version" "$maestro_cache"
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

printf 'maestro: Gerät %s, Test-App %s, %s Flow(s), Maestro %s\n' "$serial" "$package_id" "${#flows[@]}" "$maestro_version"
install_out="$("$adb_bin" -s "$serial" install -r "$apk" 2>&1)" || {
    printf '%s\n' "$install_out" >&2
    fail "Installation der Test-APK fehlgeschlagen; die Produktions-App wurde nicht berührt."
}
case "$install_out" in
    *Success*) ;;
    *)
        printf '%s\n' "$install_out" >&2
        fail "Installation der Test-APK nicht bestätigt; die Produktions-App wurde nicht berührt."
        ;;
esac

mkdir -p "$artifacts"
export MAESTRO_CLI_NO_ANALYTICS=1
set +e
"$maestro" --no-ansi --device "$serial" test \
    --debug-output "$artifacts/debug" \
    --test-output-dir "$artifacts/test" \
    --format JUNIT \
    --output "$artifacts/junit.xml" \
    "${flows[@]}"
status=$?
set -e
if [ "$status" -eq 0 ]; then
    printf 'maestro: grün. Lokale Artefakte: %s\n' "$artifacts"
else
    printf 'maestro: rot (Exit %s). Lokale Screenshots/Logs: %s\n' "$status" "$artifacts" >&2
fi
exit "$status"
