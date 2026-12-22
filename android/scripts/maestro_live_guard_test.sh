#!/usr/bin/env bash
# Self-test: the live Maestro runner's Wrangler guard fails closed on every remote target.
set -euo pipefail

script_dir="$(cd "$(dirname "$0")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"
guard="$repo_root/scripts/maestro-live-guard.mjs"
config="$repo_root/wrangler.jsonc"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

remote_config="$tmp/wrangler.remote.jsonc"
sed 's/"d1_databases": \[/"d1_databases": [\n    { "binding": "DB", "database_name": "makarra", "database_id": "x", "remote": true },/' "$config" >"$remote_config"
if ! grep -q '"remote": true' "$remote_config"; then
    printf 'guard-test: konnte remote.jsonc nicht erzeugen\n' >&2
    exit 1
fi

node "$guard" --config "$config" -- dev --local >/dev/null
printf 'guard-test: lokal akzeptiert\n'

expect_fail() {
    label="$1"
    shift
    if node "$guard" "$@" >"$tmp/out" 2>&1; then
        printf 'guard-test: FEHLER: %s wurde akzeptiert\n' "$label" >&2
        exit 1
    fi
    printf 'guard-test: %s abgelehnt (%s)\n' "$label" "$(head -n 1 "$tmp/out")"
}

expect_fail "remote config" --config "$remote_config" -- dev --local
expect_fail "--remote flag" --config "$config" -- dev --remote
expect_fail "-r flag" --config "$config" -- dev --local -r
expect_fail "missing --local" --config "$config" -- dev
expect_fail "d1 --remote" --config "$config" -- d1 execute makarra --remote
expect_fail "d1 without --local" --config "$config" -- d1 execute makarra
expect_fail "tunnel" --config "$config" -- dev --local --tunnel

local_config="$tmp/wrangler.live.jsonc"
node "$repo_root/scripts/maestro-live-local-config.mjs" --config "$config" --out "$local_config" >/dev/null
if grep -q 'custom_domain\|"routes"' "$local_config"; then
    printf 'guard-test: lokale Konfiguration enthält noch Routen\n' >&2
    exit 1
fi
node "$guard" --config "$local_config" -- dev --local >/dev/null
if node "$repo_root/scripts/maestro-live-local-config.mjs" --config "$remote_config" --out "$tmp/remote.live.jsonc" >/dev/null 2>&1; then
    printf 'guard-test: FEHLER: remote config erzeugte lokale Konfiguration\n' >&2
    exit 1
fi
printf 'guard-test: lokale Konfiguration ohne Routen erzeugt\n'
printf 'maestro-live guard self-test: ok\n'
