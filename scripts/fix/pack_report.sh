#!/usr/bin/env bash
# Hands a persona's report to the fix job. The repo is public, so artifacts are public too:
# the report is encrypted with ARTIFACT_PASSPHRASE (symmetric, like the APK artifact), which only
# jobs of this repo hold. E-mail addresses are redacted and the size is capped.
set -euo pipefail
P=${PERSONA:?PERSONA is required}
SRC="results/$P/report.md"
[ -f "$SRC" ] || { echo "No report for $P: nothing to hand over"; exit 0; }
mkdir -p fixin
head -c 100000 "$SRC" | sed -E 's/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/<email>/g' |
  openssl enc -aes-256-cbc -pbkdf2 -salt -out "fixin/$P.md.enc" -pass env:ARTIFACT_PASSPHRASE
echo "Report for $P packed for the fix job"
