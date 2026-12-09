#!/usr/bin/env bash
# Conservative PR-only documentation classification. Unknown paths,
# deletion/rename involving code, empty diff or Git error require full CI.
set -euo pipefail
base="$1"
head="$2"
paths="$(mktemp)"
trap 'rm -f "$paths"' EXIT
if ! git diff --name-only --no-renames -z "$base" "$head" -- > "$paths"; then
  echo true
  exit 0
fi
full=true
if [[ -s "$paths" ]]; then
  full=false
  while IFS= read -r -d '' path; do
    case "$path" in
      README.md|README.en.md|README.ja.md|README.ko.md|AGENTS.md|COMMUNITY.md|CONTRIBUTING.md|SECURITY.md|docs/*.md) ;;
      *) full=true; break ;;
    esac
  done < "$paths"
fi
echo "$full"
