#!/usr/bin/env bash
# Run after Claude edited the workspace. The reports it read were written by an AI agent from what the
# app showed, so treat everything it did as untrusted: keep ONLY changes under app/src and shared/src,
# revert and delete everything else, and refuse a diff that is too large.
# Writes the approved file list to $KEEP_FILE: only those files may be committed (the tests that run
# afterwards create build outputs that must not end up in the PR).
# Exit 0 = something to propose (prints "changed=true" on stdout last line), 10 = nothing to propose, 3 = too large.
set -euo pipefail
ALLOWED='^(app|shared)/src/'
MAX_LINES=${MAX_LINES:-600}
while IFS= read -r f; do
  [ -z "$f" ] && continue
  if ! [[ "$f" =~ $ALLOWED ]]; then
    if git ls-files --error-unmatch -- "$f" >/dev/null 2>&1; then git checkout -- "$f"; else rm -rf -- "$f"; fi
    echo "Reverted change outside the allowed folders: $f" >&2
  fi
done < <({ git diff --name-only; git ls-files --others --exclude-standard; } | sort -u)
git ls-files --others --exclude-standard -- app shared | grep -q . && git add -N app shared
[ -n "$(git status --porcelain -- app shared)" ] || { echo "Claude changed nothing under app/ or shared/" >&2; exit 10; }
LINES=$(git diff --numstat -- app shared | awk '{a+=$1; d+=$2} END{print a+d+0}')
echo "Changed lines: $LINES" >&2
[ "$LINES" -le "$MAX_LINES" ] || { echo "Diff has $LINES changed lines (max $MAX_LINES): not proposing it" >&2; exit 3; }
mkdir -p "$(dirname "${KEEP_FILE:-/tmp/agent-fix-keep.txt}")"
{ git diff --name-only -- app shared; git ls-files --others --exclude-standard -- app shared; } | sort -u > "${KEEP_FILE:-/tmp/agent-fix-keep.txt}"
echo "Approved files: $(wc -l < "${KEEP_FILE:-/tmp/agent-fix-keep.txt}")" >&2
echo "changed=true"
