# CI/CD and release policy

## Scope and application

Read and apply this policy when its subject matter is relevant, as directed by the root `AGENTS.md`. Follow the project constitution, approved Spec Kit artifacts and applicable scoped instructions. Resolve material conflicts before affected work. Use existing project tooling and conventions; do not introduce a framework, service, paid dependency, custom validator or new documentation artifact solely because this policy mentions it. Requirements below apply where relevant to the approved scope and risk. Record unavailable required checks separately from genuinely inapplicable checks. Never claim unperformed verification, exceed authorization or weaken requirements to obtain a pass.

## Core requirements
- Inspect and preserve existing pipelines, build/test gates and branch policies. Do not bypass failed CI, signing or mandatory approvals.
- Verify packaging, production builds, deployment prerequisites, configuration, migration and rollback procedures when applicable; distinguish dry runs from live deployment.
- Maintain relevant release notes, versioning and setup documentation. Record unavailable infrastructure or operational verification.
- Publication, merging, release, deployment and production changes require their own authorization. Verify outgoing Git identity and messages under AGENTS.md; platform metadata may be outside local control.

## Build and CI integrity
- Inspect existing pipelines, build targets, dependency setup, environment requirements and branch protection rules. Preserve required checks, signing and approvals; do not weaken CI to make a change pass.
- Verify relevant production builds, packaging, installation, configuration and supported platform compatibility using existing project tools. Record actual commands, artifacts and outcomes. Do not confuse a development build with a verified distributable release.
- Keep build inputs, lockfiles and version information reproducible where practical. Avoid publishing secrets, local configs, debug artifacts, unintended binaries or private datasets. Review dependency and license obligations.

## Release planning and readiness
- Identify the release scope, target environment, approved acceptance criteria, configuration, dependencies, migrations, compatibility risks and operational prerequisites. Keep release notes, changelog and setup/upgrade instructions accurate where applicable.
- Review required tests, security checks, performance targets, known defects and outstanding limitations. Verify rollback/restore prerequisites and migration sequencing where required; state irreversible risks explicitly.
- Use safe staging/test environments, dry runs and deployment plans where supported. Distinguish dry runs, simulations, local checks, actual CI results and live deployment verification. Do not claim a remote pipeline succeeded without observing its result.
- Separate implementation completion, feature acceptance, release readiness and authorization to release. An unchecked required release gate remains outstanding even if coding tasks are complete.

## Publication and deployment boundaries
- Commit, push, open PRs, merge, tag, publish packages, deploy, modify production data or incur costs only within explicit authorization and available permissions. A push may trigger deployment; inspect relevant automation and confirm authorization covers its effects.
- Follow AGENTS.md for native Git identity verification, outgoing commit review, attribution and preservation of user changes. Do not require custom identity or validation scripts. Platform-enforced metadata, signatures and publishing actors may be outside local control.
- Verify intended remote, branch, target environment and exact release scope before authorized publication. Never bypass mandatory reviews, signing, branch protection or failed required checks. Do not force-push or rewrite published history without explicit authorization.

## Operational verification and handover
- After an authorized deployment, verify applicable health, smoke tests, version/artifact identity, migrations and monitoring using permitted tools. If verification fails, report evidence and follow only the authorized remediation/rollback procedure.
- Record release or deployment identifiers, actual verification, known issues, rollback guidance and remaining actions in the existing release/progress record. Do not claim deployment, publication or successful rollback if not actually performed.
- Apply `testing.md`, `security.md`, `data.md` and `performance.md` where relevant. Keep required unavailable infrastructure checks open and clearly communicate readiness limitations.

## Release risk, artifact integrity and supply chain
- Identify intended audience, release scope, supported platforms, target environment, dependencies, acceptance criteria and publication permissions. Assess whether changes affect data, compatibility, security, cost or operational state.
- Build from the intended revision using approved toolchain and locked inputs where practical. Verify the actual distributable artifact, not only a development build. Record artifact identity/version and checksums, signatures, provenance or SBOM where the existing release process requires them.
- Review package contents for unintended secrets, debug data, local configuration, caches, private datasets and license obligations. Verify installation, upgrade and uninstall behavior where applicable.
- Preserve mandatory CI, branch protection, signing and approval gates. Inspect actual CI results for the intended revision; distinguish skipped, failed and unavailable jobs. Never weaken pipeline checks to obtain a pass.

## Rollout, compatibility and recovery planning
- Define deployment prerequisites, configuration, secrets, dependencies, migrations, service readiness and release sequencing. Verify compatibility between old/new clients, services and schemas when coexistence is required.
- Consider staged rollout, feature flags, canary or blue-green deployment only when supported and justified by risk. Define success/failure signals, abort conditions and authorized rollback procedures; do not introduce deployment infrastructure solely because this policy mentions it.
- For feature flags, document default state, ownership, intended lifetime, safe fallback and cleanup plan. Test both states and avoid using flags to bypass security or acceptance requirements.
- Assess data migration reversibility and backup/restore readiness with data policy. Distinguish rollback of code from rollback of state; do not promise recovery that has not been verified.
- For mobile/store, desktop, game and package releases, consider platform packaging, signing, permissions, compatibility, distribution requirements and user upgrade behavior where applicable. Do not claim store approval or successful distribution without observation.

## Publication and operational authorization
- Verify the intended repository, branch, release target, revision and exact authorized action. Check whether a push or merge triggers automatic deployment, billing, notifications or production changes. Obtain authorization covering those effects before proceeding.
- Follow AGENTS.md native Git identity and outgoing commit checks; preserve mandatory attribution and platform metadata. Do not infer identity, rewrite published history, bypass protected branches or expose credentials.
- Keep implementation acceptance, local build, CI acceptance, release readiness and live deployment as separate statuses. Never interpret permission to develop as permission to publish or deploy.
- Use existing staging, plan or dry-run tooling when appropriate. Do not represent simulated deployments as live success. Do not add new release automation, services or paid infrastructure without authorization.

## Post-release verification and incident handling
- Following an authorized rollout, verify actual version/artifact, health/readiness, representative smoke tests, migration state and relevant monitoring. Compare with approved acceptance and rollout criteria; record observed results and any unverified areas.
- If a release fails, preserve evidence, identify impact and follow authorized pause, containment or rollback procedures. Do not automatically perform destructive rollback or data changes beyond authorization. Escalate when recovery is uncertain.
- Maintain release notes, version history, compatibility notices, operational instructions and known limitations in existing documentation. Record release identifier, target, actual checks, status and outstanding actions.
- Do not declare production readiness while required release gates are failed, blocked or unverified. Do not claim publication, deployment, signing or rollback occurred unless observed. Coordinate with testing, security, data and performance policies.
