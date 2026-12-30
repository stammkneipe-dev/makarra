#!/usr/bin/env bash
# Sourced by both local Maestro runners. Keep the lock across build, install and flows.
lock_maestro() {
    exec 9>>"${TMPDIR:-/tmp}/makarra-maestro-$UID.lock"
    if [ "$(uname -s)" = Darwin ]; then
        lockf -st 0 9
    else
        flock -n 9
    fi || fail "Maestro-Sperre nicht verfügbar. Läuft bereits ein Test?"
}

select_pixel() {
    local devices count row
    devices="$("$adb_bin" devices -l 9>&-)" || fail "adb devices fehlgeschlagen."
    count="$(printf '%s\n' "$devices" | awk '$2 == "device" { n++ } END { print n+0 }')"
    [ "$count" -gt 0 ] || fail "Kein nutzbares Android-Gerät im Zustand 'device' verbunden. Nichts installiert."
    [ "$count" -eq 1 ] || fail "Mehrdeutige Geräteauswahl. Genau ein Gerät verbinden; nichts installiert."
    row="$(printf '%s\n' "$devices" | awk '$2 == "device" { print }')"
    serial="${row%%[[:space:]]*}"
    [ -n "${MAKARRA_PIXEL_SERIAL:-}" ] && [ "$serial" = "$MAKARRA_PIXEL_SERIAL" ] \
        || fail "Seriennummer stimmt nicht mit MAKARRA_PIXEL_SERIAL überein. Testgerät prüfen."
    [[ " $row " == *" model:Pixel_6 "* && " $row " == *" device:oriole "* && "$serial" != emulator-* ]] \
        || fail "Nur das freigegebene Pixel 6 (oriole) ist zulässig."
}

use_java_21() {
    local candidate
    for candidate in "${JAVA_HOME:-}" "$HOME/.local/share/mise/installs/java"/temurin-21* "$HOME/.local/share/mise/installs/java"/*21* "/Applications/Android Studio.app/Contents/jbr/Contents/Home"; do
        if [ -n "$candidate" ] && [ -x "$candidate/bin/java" ] && "$candidate/bin/java" -version 2>&1 | head -n 1 | grep -q '"21\.'; then
            export JAVA_HOME="$candidate"
            return
        fi
    done
    fail "JDK 21 nicht gefunden. JAVA_HOME auf JDK 21 setzen."
}
