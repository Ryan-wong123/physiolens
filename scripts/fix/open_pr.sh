#!/usr/bin/env bash
# Commits what guard.sh kept, pushes a branch and opens a PR. Never merges.
# Env: GH_TOKEN (needs contents+pull-requests write), RUN_ID, VALIDATION (success|failure|skipped), GITHUB_REPOSITORY.
set -euo pipefail
BR="agent-fix/run-${RUN_ID:?}"
SUMMARY=".agent-reports/summary.md"
git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
git checkout -q -b "$BR"
bash scripts/fix/stage_kept.sh
git commit -q -m "Fix issues found by the AI persona testers (run $RUN_ID)"
AUTH=$(printf 'x-access-token:%s' "$GH_TOKEN" | base64 -w0)
git -c "http.extraheader=AUTHORIZATION: basic $AUTH" push -q origin "$BR"
{
  echo "Automatic fixes for issues the AI persona testers flagged in [run $RUN_ID](https://github.com/$GITHUB_REPOSITORY/actions/runs/$RUN_ID)."
  echo
  echo "> Written by an AI from reports that an AI agent wrote while using the app. **Review every line before merging.** Nothing is merged automatically."
  echo
  echo "Unit tests (\`testDebugUnitTest\`): **${VALIDATION:-skipped}**"
  echo
  if [ -f "$SUMMARY" ]; then
    # Public PR: cap the size, stop @mentions from pinging people and neutralise raw HTML
    head -c 6000 "$SUMMARY" | sed -e 's/@/@\xe2\x80\x8b/g' -e 's/</\&lt;/g'
  fi
  echo
  echo "🤖 Generated with [Claude Code](https://claude.com/claude-code)"
} > "$RUNNER_TEMP/pr-body.md"
DRAFT=(); [ "${VALIDATION:-}" = success ] || DRAFT=(--draft)
gh pr create --base main --head "$BR" --title "Fix issues found by the AI persona testers (run $RUN_ID)" \
  --body-file "$RUNNER_TEMP/pr-body.md" "${DRAFT[@]}"
