#!/usr/bin/env bash
# String Catalogs (issue #52): merges the keys the Swift compiler recorded (.stringsdata, written
# because SWIFT_EMIT_LOC_STRINGS is on) into Shared/Localizable.xcstrings and
# Makarra/Resources/AppShortcuts.xcstrings. xcodebuild does not do this; only the Xcode IDE does.
#
#   scripts/strings-sync.sh          sync the catalogs in place after a build into build/DerivedData
#   scripts/strings-sync.sh --check  exit 1 when a sync would change a catalog (check.sh runs this)
#
# Needs a finished Debug build of the Makarra scheme in build/DerivedData (check.sh makes one).
set -euo pipefail

cd "$(dirname "$0")/.."

DERIVED_DATA="build/DerivedData"
CATALOGS=(Shared/Localizable.xcstrings Makarra/Resources/AppShortcuts.xcstrings)

STRINGSDATA=()
while IFS= read -r file; do STRINGSDATA+=(--stringsdata "$file"); done < <(
  # arm64 only: check.sh builds for the arm64 simulators, and an x86_64 leftover from another
  # build would bring back keys the code no longer has.
  find "$DERIVED_DATA/Build/Intermediates.noindex" -path '*Tests.build' -prune -o \
    -path '*/Objects-normal/arm64/*.stringsdata' -print | sort
)
[ ${#STRINGSDATA[@]} -gt 0 ] || { echo "strings-sync.sh: no .stringsdata in $DERIVED_DATA, build first" >&2; exit 1; }

# xcstringstool writes `"key" : value` and sorts plural categories by name; the committed catalogs
# use `"key": value` and CLDR order (zero, one, two, few, many, other). Rewrite to that format so a
# sync only shows real changes.
normalize() {
  /usr/bin/python3 - "$@" <<'PY'
import json, sys

ORDER = ["zero", "one", "two", "few", "many", "other"]

def walk(node, parent=None):
    if isinstance(node, dict):
        if parent == "plural":
            node = {k: node[k] for k in sorted(node, key=lambda k: ORDER.index(k) if k in ORDER else len(ORDER))}
        return {k: walk(v, k) for k, v in node.items()}
    if isinstance(node, list):
        return [walk(v) for v in node]
    return node

for path in sys.argv[1:]:
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    with open(path, "w", encoding="utf-8") as f:
        f.write(json.dumps(walk(data), indent=2, ensure_ascii=False) + "\n")
PY
}

# xcstringstool writes every object in its own order, so one added key reorders the whole
# catalog. Restore the reference catalog's order recursively and append new keys instead.
restore_order() {
  /usr/bin/python3 - "$@" <<'PY'
import json, sys

def reorder(value, reference):
    if isinstance(value, dict) and isinstance(reference, dict):
        merged = {key: reorder(value[key], reference[key]) for key in reference if key in value}
        merged.update((key, reorder(item, None)) for key, item in value.items() if key not in merged)
        return merged
    if isinstance(value, list) and isinstance(reference, list) and len(value) == len(reference):
        return [reorder(item, ref) for item, ref in zip(value, reference)]
    return value

for target, reference in zip(sys.argv[1::2], sys.argv[2::2]):
    with open(target, encoding="utf-8") as f:
        data = json.load(f)
    with open(reference, encoding="utf-8") as f:
        order = json.load(f)
    with open(target, "w", encoding="utf-8") as f:
        f.write(json.dumps(reorder(data, order), indent=2, ensure_ascii=False) + "\n")
PY
}

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
REFS=()
for catalog in "${CATALOGS[@]}"; do
  mkdir -p "$WORK/ref/$(dirname "$catalog")"
  cp "$catalog" "$WORK/ref/$catalog"
  REFS+=("$WORK/ref/$catalog")
done

if [ "${1:-}" != "--check" ]; then
  xcrun xcstringstool sync "${CATALOGS[@]}" "${STRINGSDATA[@]}"
  normalize "${CATALOGS[@]}"
  PAIRS=()
  for i in "${!CATALOGS[@]}"; do PAIRS+=("${CATALOGS[$i]}" "${REFS[$i]}"); done
  restore_order "${PAIRS[@]}"
  exit 0
fi

COPIES=()
for catalog in "${CATALOGS[@]}"; do
  mkdir -p "$WORK/$(dirname "$catalog")"
  cp "$catalog" "$WORK/$catalog"
  COPIES+=("$WORK/$catalog")
done
xcrun xcstringstool sync "${COPIES[@]}" "${STRINGSDATA[@]}"
normalize "${COPIES[@]}"
PAIRS=()
for i in "${!COPIES[@]}"; do PAIRS+=("${COPIES[$i]}" "${REFS[$i]}"); done
restore_order "${PAIRS[@]}"
for catalog in "${CATALOGS[@]}"; do
  if ! cmp -s "$catalog" "$WORK/$catalog"; then
    echo "strings-sync.sh: $catalog is out of date with the code; run ios/scripts/strings-sync.sh" >&2
    diff -u "$catalog" "$WORK/$catalog" | head -40 >&2 || true
    exit 1
  fi
done
echo "strings-sync.sh: catalogs match the code"
