# Testing policy

## Scope and application

Read and apply this policy when its subject matter is relevant, as directed by the root `AGENTS.md`. Follow the project constitution, approved Spec Kit artifacts and applicable scoped instructions. Resolve material conflicts before affected work. Use existing project tooling and conventions; do not introduce a framework, service, paid dependency, custom validator or new documentation artifact solely because this policy mentions it. Requirements below apply where relevant to the approved scope and risk. Record unavailable required checks separately from genuinely inapplicable checks. Never claim unperformed verification, exceed authorization or weaken requirements to obtain a pass.

## Core requirements
- Derive tests from requirements and risk; cover normal, boundary, invalid-input and failure cases. Establish a baseline when practical; distinguish existing failures from regressions.
- Choose focused tests for each task and broader tests for integration and final acceptance. Use real integrations where required; mocks alone do not prove runtime behavior.
- Add regression coverage for fixes where feasible; do not weaken assertions to pass. Capture commands, exit status, relevant results and unavailable checks; redact secrets.
- Select relevant methods: web (browser, responsive, accessibility, API); mobile (emulator/device, permissions, lifecycle); game (engine compilation, asset import, scenes, input, gameplay, saves); desktop (installation, OS and UI); API (contracts, auth, error cases); CLI (arguments, output, exit codes); ML (leakage, evaluation, reproducibility); cybersecurity (authorized controlled lab); infrastructure (validation, dry run, rollback); data pipeline (schema, transformations, recovery); library (public API and examples); embedded (simulation, hardware, resource constraints).
- Do not treat this list as mandatory for every task. Required unavailable checks remain open; record genuine non-applicability separately.

## Verification planning and traceability
- Derive checks from approved requirements, acceptance scenarios, constitution, risk and established CI. Link relevant requirement/task IDs to test cases or evidence. Identify prerequisite services, devices, fixtures, permissions and tooling before implementation.
- Establish a baseline when practical; record pre-existing failures separately from introduced regressions. Do not hide baseline failures or declare a failing required gate passed.
- Choose a proportionate mix of unit, integration, contract, end-to-end, runtime, visual, security, accessibility, performance and compatibility checks. Not every category is required for every task.

## Test design
- Cover normal flows, boundaries, invalid inputs, failure/recovery paths and relevant state transitions. Consider concurrency, timeouts, retries, permissions and duplicate requests when applicable.
- Write meaningful assertions about observable behavior and side effects. Avoid tests that merely mirror implementation or pass without exercising the requirement. Add regression tests for defects where feasible; demonstrate the failure before the fix when practical.
- Use deterministic fixtures, isolated test state and controlled clocks/random seeds where useful. Avoid relying on real production data, credentials or uncontrolled external services. Clean up resources safely.
- Use mocks for isolated behavior; verify real integration at appropriate boundaries when required. Never substitute mock-only results, compilation or static inspection for mandatory device, browser, engine or live integration checks.
- Do not delete failing tests, weaken assertions, change acceptance criteria or disable gates merely to obtain green results. Investigate flaky tests and record evidence; retries do not erase failures.

## Execution and evidence
- Run focused checks while implementing and broader regression/integration checks at meaningful milestones. Verify actual command exit status, output, test counts and relevant failures; ensure tests really executed rather than being skipped or undiscovered.
- Record commands, environment/version where relevant, outcome, failed/skipped checks and evidence references in the existing progress record. Redact secrets and sensitive data. Distinguish passed, failed, blocked, not run and not applicable.
- Review the implementation diff, correct discovered issues and rerun affected checks. Maintain an explicit final acceptance gate across affected features; use applicable Spec Kit analysis/convergence without assuming it proves runtime behavior.

## Project-specific verification guidance
| Project type | Candidate checks (select by scope and risk) |
| --- | --- |
| Web | Build, routes, real browser interactions, responsive layouts, accessibility, API integration |
| Mobile | Compilation, emulator/device, lifecycle, permissions, network loss, supported OS |
| Game | Engine compilation, asset import, scenes, gameplay, input, save/load, target build |
| Desktop | Installation, UI workflows, OS compatibility, packaging, file permissions |
| API/service | Contracts, authentication/authorization, errors, timeouts, idempotency, integration |
| CLI | Arguments, output, exit status, pipes, invalid input, supported shells/platforms |
| ML/data | Split integrity, leakage, reproducibility, metrics, transformations, drift where applicable |
| Cybersecurity | Authorized controlled lab, expected detections/behavior, safety boundaries |
| Infrastructure | Configuration validation, plan/dry run, policy, rollback assumptions |
| Library/SDK | Public interfaces, compatibility, consuming examples, package tests |
| Embedded | Compilation, simulation, hardware, timing and resource limits |

## Completion gate
- Confirm all required acceptance checks passed and evidence is preserved before checking off the corresponding task. Independent subtasks may close if their own requirements pass; dependent acceptance gates remain open.
- If a required tool, device or service is unavailable, record the exact missing capability and outstanding verification; do not fabricate results or classify it as inapplicable for convenience. Continue independent authorized work.

## Advanced test selection and risk-based coverage
- Map acceptance scenarios and important failure modes to actual checks. For high-impact paths, include unauthorized operations, malformed inputs, resource exhaustion, recovery, concurrency and compatibility as applicable. Identify untested requirements explicitly.
- Use contract tests for independently evolving interfaces, property-based tests for invariants and broad input domains, fuzz testing for parsers and untrusted input, and mutation testing when assertion effectiveness warrants it. Use existing tooling or obtain authorization before adding tools; none is mandatory for every project.
- Test state transitions, boundary values, empty and large inputs, encoding, time zones, daylight saving changes and precision where relevant. Use representative data rather than only happy-path examples.
- For distributed systems, exercise partial outages, delayed/duplicated events, retry behavior, ordering, consistency and recovery in controlled environments. For concurrency, use reproducible synchronization or stress tests where feasible; record nondeterminism.
- Verify backward compatibility with supported versions, migrations and public interfaces. Where applicable, test upgrade, downgrade limitations and recovery against representative existing state.
- For accessibility, performance and security, use the respective specialized policies. Distinguish automated checks from manual inspection; neither substitutes for the other when both are required.
- Treat coverage percentages as indicators, not proof of correctness. Honor approved thresholds; inspect important uncovered paths. Do not inflate coverage with meaningless tests or invent thresholds.

## Test environment and reliability
- Record the tested revision, runtime, dependencies and relevant environment configuration. Isolate test accounts, databases, temporary directories and ports. Ensure cleanup does not touch unrelated data.
- Prefer reproducible fixtures, controlled randomness and explicit timeouts. Avoid tests depending on execution order or uncontrolled external state. Verify test discovery and skip conditions.
- If a test fails intermittently, preserve the original result and investigate timing, shared state and environment differences. Quarantine only with authorization and a documented owner/next action; a retry pass does not erase prior failures.
- For costly, destructive or external integration tests, use authorized representative environments and limits. Do not run load tests, send real messages or trigger billing merely to validate a feature.
- When testing generated artifacts or builds, verify the intended artifact rather than a stale cached build. Ensure test configuration matches the acceptance target; document differences.

## Verification levels and evidence
| Level | Required outcome where applicable |
| --- | --- |
| Task | Focused checks tied to task acceptance criteria and diff review |
| Feature | Cross-component integration, affected regressions and requirement traceability |
| Project | Applicable full build, test suite, critical user journeys and convergence |
| Release | Target artifact, supported environment, CI and operational gates under release policy |

- Record each material check as passed, failed, blocked, not run or not applicable, with command or manual procedure, actual outcome and relevant evidence reference. Include exit status and counts where available; for manual checks describe observed behavior.
- For a known baseline failure, provide evidence that it predates the change and assess impact. Do not waive an approved required gate without authorization; independent tasks may still close.
- If required tools are unavailable, perform useful substitute checks only as partial evidence. State the missing verification, why it matters and how to reproduce it in a capable environment.

## Prohibited practices and final gate
- Never fabricate test output, screenshots, coverage, timing, environment access or independent review. Do not change assertions to accept incorrect behavior, disable checks, conceal skips or treat mocks as real integration.
- Do not classify a failed or unavailable required check as not applicable. Do not use a single successful command as proof of all acceptance criteria.
- Before marking a task complete, review traceability, execution evidence, regressions and unresolved issues. Preserve status in the authoritative tasks.md and existing progress record under AGENTS.md. If a broader gate fails, reopen affected tasks where their criteria are invalidated and keep the gate open.
