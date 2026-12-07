# AI agent testing for PhysioLens

Vendored from [pierridotite/mobile-agent-testers](https://github.com/pierridotite/mobile-agent-testers) (MIT, see `LICENSE`).
Each persona is a Claude Code agent driving its own Android emulator on a GitHub Actions runner.
It uses the app like a new user and writes a bug report with screenshots.

PhysioLens defaults are set in `.github/workflows/agent-testers.yml`: app at repo root,
`app_id=com.example.chorevo`, Android only (`ios_personas=none`).

## One-time setup (on your machine)

`results_public.pem` is deliberately not committed: reports are encrypted to *your* key.

```bash
./setup.sh      # needs gh + openssl; creates the key pair, ARTIFACT_PASSPHRASE and your Claude token secret
git add results_public.pem && git commit -m "Add results public key" && git push
```

## Run

```bash
gh workflow run agent-testers.yml -f android_personas=anna,malik
bash scripts/collect.sh <run id>    # decrypts reports to runs/<id>/SUMMARY.md
```

PhysioLens feature run (auth, feed, practice, upload, profile): `-f brief=briefs/chorevo.md` (note: this brief file was deleted in an earlier cleanup; see the tracked follow-up issue). Reproduce a bug: `-f bug_report="steps..."`.
All inputs: `configuration.md`.

## Notes

- iOS is off by default: PhysioLens's `iosApp` is generated from `project.yml` (XcodeGen), which the auto-build may not handle. Try `-f ios_personas=clara` and set `ios_build`/`ios_app_path` if it fails.
- PhysioLens uses Firebase; agents hit the real backend configured in `app/google-services.json`. Point the build at a test project if you don't want test data in production.
- Cost is roughly $0.15 to $0.55 per phone in model usage.
- Workflows only run once on the default branch (or via `gh workflow run --ref <branch>` once the file exists there).

## Automatic fixes (PhysioLens addition)

After a run on `main` whose Android personas all succeeded, the `fix` job reads the personas' reports and opens a
**pull request** with proposed fixes. It never merges. How it stays safe on a public repo:

- The reports reach the job through an artifact encrypted with `ARTIFACT_PASSPHRASE` (e-mails redacted); the
  normal encrypted results are untouched and still only you can decrypt them.
- The reports are untrusted text. Claude in this job has file tools only (no shell, network or git credentials),
  `scripts/fix/guard.sh` discards every change outside `app/src` and `shared/src` and refuses a diff over 600 lines.
- The PR text is public: it is capped, `@mentions` are defused and HTML is escaped. Review it like any other PR.
- The job runs `testDebugUnitTest`; the PR is a draft if the tests fail.

Settings: turn it off with the repository variable `AGENT_AUTOFIX=false`; choose the model with `AGENT_FIX_MODEL`
(default `sonnet`). Opening the PR needs *Settings, Actions, General, "Allow GitHub Actions to create and approve
pull requests"*, or an `AGENT_FIX_TOKEN` secret (a fine-grained token with contents and pull-requests write).
PRs opened with the default token do not start your CI checks: close and reopen the PR, or use `AGENT_FIX_TOKEN`.
