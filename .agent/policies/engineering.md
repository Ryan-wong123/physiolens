# Engineering policy

## Scope and application

Read and apply this policy when its subject matter is relevant, as directed by the root `AGENTS.md`. Follow the project constitution, approved Spec Kit artifacts and applicable scoped instructions. Resolve material conflicts before affected work. Use existing project tooling and conventions; do not introduce a framework, service, paid dependency, custom validator or new documentation artifact solely because this policy mentions it. Requirements below apply where relevant to the approved scope and risk. Record unavailable required checks separately from genuinely inapplicable checks. Never claim unperformed verification, exceed authorization or weaken requirements to obtain a pass.

## Core requirements
- Discover existing architecture, conventions, supported platforms, runtime and build commands; prefer the smallest coherent change.
- Respect module boundaries and public interfaces; document consequential architectural decisions in existing plans or ADRs. Avoid speculative abstractions and unrelated refactors.
- Prefer existing dependencies or standard libraries; assess compatibility, maintenance, security and licenses. Update lockfiles through the intended package manager; avoid unapproved major upgrades and untrusted install scripts.
- Separate configuration from logic; document required variables without values, validate configuration, and preserve development/test/staging/production separation.
- Maintain setup, usage, API and architecture documentation alongside changes; record technical debt with impact, rationale and authorized follow-up. Do not silently expand scope.
- Consider backwards compatibility, localization and supported platforms when affected.

## Discovery and implementation planning
- Inspect the working tree, architecture, manifests, lockfiles, supported runtimes, toolchain, setup instructions, CI and existing tests before changing code. Identify the supported platform/version matrix and actual build/test commands. Establish a baseline when practical.
- Identify affected components, public interfaces, dependencies, configuration, external services and failure modes. Trace each change to the relevant requirement and task. Resolve consequential ambiguity before implementation; make routine reversible decisions independently within scope.
- Prefer existing conventions and the smallest coherent change; do not rewrite working components or add speculative abstractions. Keep project-wide rules in the constitution and feature-specific decisions in the existing plan or appropriate existing documentation.

## Architecture and maintainability
- Keep responsibilities cohesive, dependencies explicit and module boundaries intact. Separate presentation, domain logic and infrastructure when appropriate to the established architecture. Avoid circular dependencies and duplicated business rules.
- Reuse existing interfaces and components where appropriate; introduce abstractions only when justified by actual requirements. Favor readable naming, consistent formatting, appropriate types and concise comments explaining non-obvious decisions.
- Handle invalid inputs, expected failures, resource cleanup, cancellation, timeouts and concurrency where applicable. Do not silently swallow exceptions. Use bounded retries only for suitable transient failures; consider idempotency, backoff and duplicate side effects.
- Preserve compatibility of APIs, file formats, configuration, schemas and saved state. Document authorized breaking changes and migration paths. Consider localization, time zones, Unicode, units and platform differences where relevant.
- For generated code, identify the source of truth and regenerate through the supported workflow rather than editing generated output blindly.

## Dependencies and reproducibility
- Prefer the standard library and existing dependencies. Evaluate necessity, supported versions, security, maintenance, licensing, transitive dependencies and package provenance. Use trusted registries and project-approved tooling.
- Update manifests and lockfiles together using the intended package manager; avoid unrelated upgrades. Never execute arbitrary installation scripts without inspection and appropriate authorization.
- Make builds reproducible where practical: record runtime/toolchain versions, documented setup steps, required services and environment-specific prerequisites. Do not depend on undocumented global packages or machine-specific paths.
- Separate configuration from application logic. Validate configuration and fail clearly on missing required values; maintain safe example configurations without actual secrets. Preserve environment isolation.

## Documentation and living artifacts
- Update the existing authoritative spec when intended behavior changes, plan when design changes, and tasks when work changes. Preserve unaffected requirements and stable identifiers. Do not create competing permanent specifications or regenerate verified task history.
- Keep setup, usage, configuration, interface contracts and architecture documentation consistent with actual supported behavior. Record consequential decisions and trade-offs in existing plans or ADRs when warranted.
- Record deferred work and technical debt with impact, rationale and next action; do not silently expand scope or label incomplete functionality finished. Remove unintended debug code, dead temporary files and unapproved placeholders.

## Review gate
- Inspect the task-related diff for scope, correctness, complexity, compatibility, failure handling, dependency/configuration changes and documentation consistency.
- Apply `testing.md` for verification and other relevant policies. Confirm required checks actually ran and evidence addresses acceptance criteria. Record remaining risks before task completion under AGENTS.md.

## Advanced architecture and lifecycle decisions
- Identify architectural invariants, ownership boundaries and dependency direction before changing shared components. Evaluate alternatives against correctness, maintainability, interoperability, operational complexity and cost; record consequential choices and rejected alternatives in the existing plan or ADR convention.
- For distributed systems, explicitly consider network partitions, partial failures, duplicate/out-of-order messages, clock skew, consistency requirements and failure isolation. Define ownership of state and recovery semantics; avoid claiming exactly-once delivery without end-to-end evidence.
- For concurrent code, identify shared mutable state, synchronization and lifecycle ownership; test race conditions, deadlocks, cancellation and shutdown as applicable. Prefer bounded resource use and predictable cleanup.
- For APIs and libraries, document compatibility guarantees, versioning and deprecation behavior; distinguish additive from breaking changes. Verify consumers, serialization, error contracts and supported upgrade paths. Do not silently change public defaults.
- For plugins, extension points and generated interfaces, validate compatibility with host versions and isolate failure of optional components. For embedded or native code, consider resource ownership, memory safety, hardware constraints and target toolchains.

## Implementation discipline and maintainability
- Prefer deterministic behavior where appropriate; make clocks, randomness and external dependencies controllable for tests without weakening production behavior. Use precise types and explicit units, encodings and null semantics.
- Validate at boundaries and preserve invariants internally. Distinguish expected domain errors from unexpected failures; propagate actionable context without exposing sensitive values.
- Make retries bounded and safe; consider exponential backoff, jitter and idempotency where appropriate. Do not retry permanent errors or repeat side effects blindly.
- Use existing formatter, linter, compiler and type checker; avoid repository-wide formatting changes unless authorized. Keep diffs focused and review generated files and lockfile changes separately.
- For dependencies, evaluate alternatives, transitive risk, supported versions, maintenance and license compatibility. Avoid downloading mutable, unpinned build inputs where reproducibility matters. Check that licenses permit intended distribution.
- When updating tooling, distinguish project dependencies from local agent tooling; record required versions and verify existing workflows. Do not modify unrelated global configuration.
- Keep configuration precedence explicit; validate required settings and use safe defaults. Document setup for clean environments; avoid embedding developer-specific paths or relying on undeclared services.
- Where applicable, design for upgrade, recovery, graceful shutdown and safe cleanup of temporary files, handles, connections and background work.

## Prohibited practices
- Do not introduce speculative infrastructure, unnecessary microservices, premature abstractions or broad rewrites to solve a narrowly scoped task.
- Do not conceal incomplete behavior behind fake implementations, unconditional success responses, swallowed exceptions or production mocks.
- Do not introduce incompatible changes, license obligations, costs or new trust boundaries without the necessary review and authorization.
- Do not regenerate existing living artifacts in a way that loses stable identifiers, verified history or unaffected requirements.

## Failure handling, evidence and completion
- When a build or implementation fails, capture the failure, reproduce if practical, identify a hypothesis and make a scoped correction; rerun affected checks. Avoid unchanged retry loops. Record unresolved blockers and proceed only with independent eligible work.
- Record material design choices, affected interfaces, dependency/configuration changes, compatibility risks and verification outcomes in existing artifacts. Distinguish accepted technical debt from unapproved omissions.
- Before completion, confirm design consistency, focused diff, error handling, compatibility, dependency integrity, documentation and applicable tests. If a consequential decision exceeds authorization, leave affected work open. Do not require a new ADR or separate report for routine changes.
