# Data and migration policy

## Scope and application

Read and apply this policy when its subject matter is relevant, as directed by the root `AGENTS.md`. Follow the project constitution, approved Spec Kit artifacts and applicable scoped instructions. Resolve material conflicts before affected work. Use existing project tooling and conventions; do not introduce a framework, service, paid dependency, custom validator or new documentation artifact solely because this policy mentions it. Requirements below apply where relevant to the approved scope and risk. Record unavailable required checks separately from genuinely inapplicable checks. Never claim unperformed verification, exceed authorization or weaken requirements to obtain a pass.

## Core requirements
- Preserve existing data; validate schema and integrity, use versioned migrations where appropriate and assess compatibility, backup and rollback risks.
- Test migrations against safe representative data; never modify production data without explicit authorization. Protect personal data, retention and access controls.
- For ML/data pipelines, record dataset provenance, versions, reproducible configuration, split boundaries, leakage checks, evaluation criteria and limitations; distinguish training and held-out evaluation.
- Verify transformations, migrations, failure recovery and integrity; document unresolved risks.

## Data modeling and integrity
- Identify data ownership, schemas, relationships, constraints, classification, lifecycle, consumers and compatibility requirements. Use appropriate types, validation, uniqueness, referential integrity and transaction boundaries.
- Consider concurrency, duplicate events, idempotency, partial failure, ordering, timezone/encoding and null/missing values where relevant. Avoid silent truncation, loss or corruption.
- Preserve user data and supported formats. Document authorized schema/contract changes in existing living artifacts and update affected consumers/tests.

## Storage, privacy and migrations
- Apply least privilege, approved retention and deletion rules, and appropriate protection for sensitive data. Use sanitized or synthetic fixtures; do not access or modify production data without explicit authorization.
- Use versioned migrations or the project's established schema mechanism. Review compatibility with existing versions, data volume, locks/downtime, backfills, integrity and rollout order. Prefer reversible or staged changes when practical; document irreversible operations and obtain approval.
- Identify backup, restore and rollback prerequisites and validate them in a safe representative environment when required. Never claim backup recovery was verified without an actual appropriate recovery check. Test migration paths from supported versions, including partial failure and integrity after migration.

## Pipelines and machine learning
- Record dataset source, license/consent where applicable, schema, version, provenance and transformations. Validate missing values, duplicates, labels, distribution and data quality; document relevant assumptions and limitations.
- Prevent leakage by respecting entity/group/time boundaries and fitting preprocessing only on authorized training data. Keep held-out evaluation independent of model/threshold selection. Preserve split definitions, seeds, versions and reproducible configuration.
- Select metrics from approved objectives and risks; report relevant denominators, class imbalance, uncertainty and subgroup performance where warranted. Compare against appropriate baselines; do not cherry-pick results or claim generalization beyond the evaluated data.
- Track model/data artifact versions, training/inference feature parity and deployment compatibility where applicable. Consider drift, monitoring and rollback for deployed models. Do not overwrite accepted experiment evidence silently.

## Verification and evidence
- Test transformations, schema constraints, migration integrity, transactions, failure/recovery and relevant access controls. Compare expected and actual record counts or checksums where useful; use representative non-production data.
- For ML verify split integrity, leakage checks, reproducibility and actual evaluation results. Record commands/configuration, outcomes and limitations without exposing sensitive records.
- Apply `security.md`, `testing.md` and `release.md` when relevant. Leave required data integrity, migration or model acceptance gates outstanding if evidence is incomplete.

## Data governance and contract evolution
- Identify data owners, consumers, classification, authoritative sources, retention/deletion requirements, access boundaries and applicable constraints. Minimize collection and define how derived data inherits relevant restrictions. Avoid inventing retention schedules or compliance claims.
- Define schema invariants, identifiers, units, precision, encoding, timezone and null semantics. Validate at ingestion and enforce appropriate integrity constraints; distinguish missing, invalid, unknown and default values.
- For evolving schemas and event contracts, assess compatibility across supported producers and consumers. Use versioning or staged expand/migrate/contract approaches where appropriate; verify old and new versions can coexist when required.
- For distributed or asynchronous data flows, address duplicates, ordering, idempotency, retries, late events, partial failures and reconciliation. Do not claim exactly-once processing without evidence.

## Migration, backup and recovery
- Inspect current schema/version, representative data volume, dependencies, locks, transaction boundaries, downtime and rollout sequencing. Test migrations from supported versions using safe representative fixtures; include partial failure and rerun behavior where appropriate.
- Plan backfills with bounded batches, validation, checkpoints and recovery where warranted. Verify record counts, constraints, checksums or domain invariants before and after; investigate discrepancies rather than discarding records.
- Identify whether rollback is genuinely reversible; distinguish application rollback from schema/data rollback. Record irreversible operations and obtain authorization before destructive migrations or production changes.
- Where recovery is required, identify backup freshness, restore prerequisites, recovery objectives and access controls. Verify restoration in an authorized environment; a backup file alone is not evidence of recovery. Do not invent recovery objectives.

## Data pipelines, analytics and ML lifecycle
- Track source versions, transformations, provenance, licenses/consent, schema, quality checks and artifact identity. Validate missingness, duplicate records, label correctness, outliers, distribution shifts and expected record counts; document exclusions and their impact.
- For pipelines, test schema changes, reprocessing, incremental checkpoints, late-arriving data, failure recovery and idempotency. Quarantine invalid data according to approved requirements; do not silently drop records or alter source evidence.
- Separate training, validation and held-out testing by appropriate entity/group/time boundaries. Fit preprocessing only on permitted training data, prevent target leakage and do not tune thresholds on held-out results. Record split definitions, seeds, code/data versions and configuration.
- Evaluate against suitable baselines using approved metrics, denominators, uncertainty, class imbalance and subgroup or temporal performance where relevant. Report limitations and failure modes; distinguish synthetic, retrospective and real-world evidence.
- For deployed models, verify feature parity, model version, input validation, inference compatibility, resource requirements and fallback behavior. Assess drift, quality monitoring, retraining triggers and rollback according to approved scope; never silently replace accepted evaluation artifacts.
- For AI-generated or externally sourced data, document provenance, quality limitations, privacy and license constraints; validate suitability rather than assuming correctness.

## Prohibited practices and completion
- Never access or alter production data without authorization, use unapproved private records as fixtures, silently truncate data, erase audit evidence or leak held-out data into model selection.
- Record schema/contract changes, migration results, recovery evidence, dataset/model versions, actual metrics and unresolved risks in existing artifacts. Coordinate with security, testing and release policies.
- Required data integrity, migration, recovery or model acceptance gates remain open when checks fail or are unavailable. Distinguish a successful dry run from verified live migration or restoration.
