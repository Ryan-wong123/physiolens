#!/usr/bin/env bash
# Stages exactly the files guard.sh approved (KEEP_FILE), nothing else: the unit tests that ran in between
# generate build outputs and schemas under app/ and shared/ that must not end up in the PR.
set -euo pipefail
KEEP=${KEEP_FILE:?KEEP_FILE is required}
[ -s "$KEEP" ] || { echo "No approved files" >&2; exit 10; }
while IFS= read -r f; do
  [[ "$f" =~ ^(app|shared)/src/ ]] || { echo "Refusing to stage $f" >&2; exit 1; }
  git add -- "$f"
done < "$KEEP"
echo "Staged $(git diff --cached --name-only | wc -l) files" >&2
