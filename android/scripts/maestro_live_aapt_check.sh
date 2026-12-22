#!/usr/bin/env bash
# Offline APK contract check for the live Maestro variant (no device).
set -euo pipefail

script_dir="$(cd "$(dirname "$0")" && pwd)"
android_dir="$(cd "$script_dir/.." && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
aapt2_bin="${AAPT2:-$sdk/build-tools/36.0.0/aapt2}"
dexdump_bin="${DEXDUMP:-$sdk/build-tools/36.0.0/dexdump}"
[ -x "$aapt2_bin" ] || { printf 'aapt-check: aapt2 fehlt: %s\n' "$aapt2_bin" >&2; exit 1; }
[ -x "$dexdump_bin" ] || { printf 'aapt-check: dexdump fehlt: %s\n' "$dexdump_bin" >&2; exit 1; }

live="$android_dir/app/build/outputs/apk/foss/maestroLive/app-foss-maestroLive.apk"
fake="$android_dir/app/build/outputs/apk/foss/maestro/app-foss-maestro.apk"
debug="$android_dir/app/build/outputs/apk/foss/debug/app-foss-debug.apk"

fail() { printf 'aapt-check: Fehler: %s\n' "$*" >&2; exit 1; }

for apk in "$live" "$fake" "$debug"; do
    [ -f "$apk" ] || fail "APK fehlt: $apk"
done

live_badging="$("$aapt2_bin" dump badging "$live")"
case "$live_badging" in
    *"package: name='dev.stammkneipe.makarra.maestro.live'"*) ;;
    *) fail "Live-App-ID falsch" ;;
esac
case "$live_badging" in
    *"launchable-activity: name='dev.stammkneipe.makarra.maestro.live.MaestroLiveActivity'"*) ;;
    *) fail "Live-Launcher-Activity falsch" ;;
esac

live_permissions="$("$aapt2_bin" dump permissions "$live")"
case "$live_permissions" in
    *android.permission.INTERNET*) ;;
    *) fail "Live-APK hat kein INTERNET" ;;
esac
for forbidden in android.permission.health. android.permission.SCHEDULE_EXACT_ALARM android.permission.RECEIVE_BOOT_COMPLETED android.permission.FOREGROUND_SERVICE android.permission.POST_NOTIFICATIONS; do
    case "$live_permissions" in
        *"$forbidden"*) fail "Live-APK hat unerwartete Berechtigung: $forbidden" ;;
    esac
done

fake_permissions="$("$aapt2_bin" dump permissions "$fake")"
case "$fake_permissions" in
    *android.permission.INTERNET*) fail "Fake-Maestro-APK hat INTERNET" ;;
esac

live_net="$("$aapt2_bin" dump xmltree "$live" --file res/xml/network_security_config.xml)"
case "$live_net" in
    *"cleartextTrafficPermitted=false"*"cleartextTrafficPermitted=true"*"127.0.0.1"*) ;;
    *) fail "Live-Netzwerkkonfiguration erlaubt nicht nur 127.0.0.1" ;;
esac
case "$live_net" in
    *10.0.2.2*|*makarra.stammkneipe.dev*) fail "Live-Netzwerkkonfiguration enthält fremde Hosts" ;;
esac

debug_net="$("$aapt2_bin" dump xmltree "$debug" --file res/xml/network_security_config.xml)"
case "$debug_net" in
    *"cleartextTrafficPermitted=true"*10.0.2.2*) ;;
    *) fail "Debug-Netzwerkkonfiguration verändert" ;;
esac
case "$debug_net" in
    *127.0.0.1*) fail "Debug-Netzwerkkonfiguration enthält 127.0.0.1" ;;
esac

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
unzip -q "$live" 'classes*.dex' -d "$tmp"
: >"$tmp/classes.txt"
for dex in "$tmp"/classes*.dex; do
    [ -f "$dex" ] || continue
    "$dexdump_bin" "$dex" 2>/dev/null | grep 'Class descriptor' >>"$tmp/classes.txt" || true
done
grep -Eq "Ldev/stammkneipe/makarra/maestro/live/MaestroLiveActivity;" "$tmp/classes.txt" || fail "Live-Activity fehlt im Dex"
if grep -Eq "Ldev/stammkneipe/makarra/maestro/(MaestroApi|MaestroFixture|MaestroScenes|MaestroActivity|MaestroPersistentDraftStore|DenyNetworkInterceptor)(\\$|;)" "$tmp/classes.txt"; then
    fail "Live-Dex enthält Fake-Maestro-Klassen"
fi
for required in MemoryDraftStore MemoryTokenStore MemoryTrainingPrefs MemoryReminder; do
    grep -Fq "Ldev/stammkneipe/makarra/maestro/shared/$required;" "$tmp/classes.txt" || fail "Live-Dex enthält $required nicht"
done

printf 'maestro-live aapt check: ok (INTERNET nur live, Cleartext nur 127.0.0.1, Debug unverändert, Dex ohne MaestroApi/MaestroFixture)\n'