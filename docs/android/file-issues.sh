#!/bin/sh
# Files the Android issues. Needs a GitHub token with issues:write.
# The plan agent's token was metadata=read and cannot run this.
set -eu
repo="${1:-henrysachs/makarra}"
dir="$(CDPATH= cd -- "$(dirname "$0")" && pwd)/issues"

gh label create "area:android" --repo "$repo" --color "1D76DB" --description "Native Android app" --force
gh label create "area:wear" --repo "$repo" --color "5319E7" --description "Wear OS companion" --force
gh label create "area:health" --repo "$repo" --color "0E8A16" --description "Health Connect" --force
n=1
while [ "$n" -le 10 ]; do
  gh label create "phase:$n" --repo "$repo" --color "FBCA04" --description "Android plan phase $n" --force
  n=$((n + 1))
done
gh label create "priority:high" --repo "$repo" --color "B60205" --description "Do this before later phases" --force
gh label create "priority:medium" --repo "$repo" --color "D93F0B" --description "After the workout loop works" --force
gh label create "priority:low" --repo "$repo" --color "C5DEF5" --description "After logging parity" --force

file_issue() {
  file="$1"
  title="$(head -n 1 "$file" | sed 's/^# //')"
  labels="$(awk -F': ' '/^Labels: / { print $2; exit }' "$file" | tr -d '`' | tr -d ' ')"
  body="$(mktemp)"
  awk 'NR > 1 && !/^Labels: /' "$file" > "$body"
  # shellcheck disable=SC2086
  gh issue create --repo "$repo" --title "$title" --body-file "$body" --label "$labels"
  rm -f "$body"
}

for file in "$dir"/[0-9][0-9]-*.md; do
  case "$file" in
    *00-tracking.md) continue ;;
  esac
  file_issue "$file"
done

file_issue "$dir/00-tracking.md"
echo "Replace the checklist comments in docs/android/PLAN.md with the URLs above."
