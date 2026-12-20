#!/usr/bin/env bash
# Copies the images of migrations/0043_catalog_stretching_cardio.sql into the public R2 bucket
# makarra-images as <id>/<n>.jpg (PLAN.md "Seed data"), from the pinned free-exercise-db snapshot.
# data/catalog-images-0043.txt lists "<target> <source>" per line. Writes to production R2:
# run only with Henry's approval, before the migration is applied remotely.
#   scripts/upload-catalog-images.sh            # downloads, checks, uploads
#   scripts/upload-catalog-images.sh --dry-run  # downloads and checks only
set -euo pipefail

PIN=fe40028def68793fbd5c652402420a4c63d28a1e
BASE="https://raw.githubusercontent.com/stammkneipe-dev/free-exercise-db/$PIN/exercises"
LIST="$(dirname "$0")/../data/catalog-images-0043.txt"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

while read -r target source; do
  mkdir -p "$WORK/$(dirname "$target")"
  curl -sfL -o "$WORK/$target" "$BASE/$source"
  [[ "$(head -c 3 "$WORK/$target" | od -An -tx1 | tr -d " \n")" == "ffd8ff" ]] || { echo "not a JPEG: $source" >&2; exit 1; }
done < "$LIST"

echo "downloaded $(wc -l < "$LIST" | tr -d ' ') images"

[[ "${1:-}" == "--dry-run" ]] && exit 0

while read -r target _; do
  pnpm exec wrangler r2 object put "makarra-images/$target" --file "$WORK/$target" \
    --content-type image/jpeg --remote
done < "$LIST"
