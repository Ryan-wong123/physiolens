# Performance and observability policy

## Scope and application

Read and apply this policy when its subject matter is relevant, as directed by the root `AGENTS.md`. Follow the project constitution, approved Spec Kit artifacts and applicable scoped instructions. Resolve material conflicts before affected work. Use existing project tooling and conventions; do not introduce a framework, service, paid dependency, custom validator or new documentation artifact solely because this policy mentions it. Requirements below apply where relevant to the approved scope and risk. Record unavailable required checks separately from genuinely inapplicable checks. Never claim unperformed verification, exceed authorization or weaken requirements to obtain a pass.

## Core requirements
- Identify measurable project requirements and relevant latency, throughput, frame rate, CPU, memory, storage, network or battery metrics.
- Measure baseline and changed behavior under comparable conditions; optimize evidence-based bottlenecks without unnecessary complexity. Document methodology and trade-offs.
- Provide appropriate logging, error context, health/readiness checks, metrics and tracing where relevant. Avoid sensitive data and excessive logging.
- Do not claim performance improvements or operational readiness without actual measurement.

## Requirements and measurement
- Identify relevant measurable acceptance criteria from the spec/plan: latency percentiles, throughput, frame time/FPS, CPU, memory, storage, network, startup time, battery or cost/resource budgets. Do not invent mandatory targets; establish representative baselines when useful.
- Measure before optimizing. Use existing profiling/benchmark tools and comparable hardware, configuration, workloads, data sizes and warm-up conditions. Record methodology, sample size, environment and limitations; distinguish synthetic tests from production behavior.
- Examine distributions and tail behavior where relevant rather than relying solely on averages. Do not infer improvements from code changes alone or claim scalability beyond tested conditions.

## Optimization and reliability
- Investigate evidence-based bottlenecks in algorithms, queries, I/O, rendering, allocation, caching, serialization and concurrency as applicable. Prefer simple changes with measurable impact; avoid premature optimization.
- Consider cache invalidation, freshness, consistency, memory limits, bounded queues, backpressure, timeouts, retries and resource cleanup. Preserve correctness and security under load; do not sacrifice acceptance criteria to improve a metric.
- For games/mobile consider frame budgets, asset loading, memory pressure, battery and target-device behavior. For services consider tail latency, contention, dependency limits and failure isolation. For ML consider training/inference costs and quality/latency trade-offs.
- Perform authorized load/stress tests only in safe environments within resource and cost limits; do not generate disruptive traffic against production or third-party systems without permission.

## Observability and diagnostics
- Provide actionable errors and appropriate structured logs, correlation identifiers, metrics, tracing and health/readiness signals where relevant to the architecture. Distinguish health from readiness and avoid exposing sensitive details.
- Use appropriate logging levels, sampling, retention and cardinality; avoid credentials, personal data and excessive telemetry. External monitoring services require authorization when they introduce data sharing or cost.
- Document operational failure modes, diagnostics and relevant alerting or recovery guidance when in scope. Do not claim monitoring is configured or healthy unless verified.

## Verification
- Repeat comparable measurements after changes, run correctness/regression checks and report trade-offs, resource impact and unmet targets. Preserve evidence and distinguish unavailable runtime/load checks from completed ones.
- Coordinate with `testing.md`, `security.md` and `release.md` as applicable. Do not mark required performance or operational acceptance complete without actual supporting evidence.

## Capacity, budgets and measurement design
- Identify workloads, target environments, expected concurrency, data volumes, peak patterns and approved latency, throughput, resource or cost budgets. For operational systems consider service objectives, dependency limits and capacity assumptions; do not invent numerical targets.
- Establish baseline measurements with comparable versions, configurations, hardware, datasets, warm-up, duration and sample sizes. Record cold/warm behavior, distributions and tail latency where relevant; distinguish local/synthetic tests from production observations.
- Use profiling to identify bottlenecks before optimizing. Consider algorithmic complexity, query plans, allocations, I/O, network calls, rendering, serialization, contention and external dependencies. Record limitations of measurements and avoid claiming causation from uncontrolled comparisons.
- Select relevant load, stress, spike, endurance or capacity tests based on risk and authorization. Establish safe traffic, resource, time and cost limits and stop conditions. Never run disruptive tests against unauthorized systems or production.

## Performance engineering and resilience
- Prefer measurable improvements with minimal complexity. Preserve functional correctness, security, data integrity and accessibility; evaluate trade-offs between latency, throughput, quality, memory and cost.
- For services, evaluate pooling, batching, bounded queues, backpressure, timeout budgets, retry amplification, concurrency limits and graceful degradation. Define cache ownership, freshness, invalidation and consistency; avoid unbounded caches or queues.
- For storage, examine indexing, query plans, pagination, data growth and write amplification; verify changes do not compromise integrity or migration safety.
- For UI/game/mobile, evaluate startup, frame time, jank, responsiveness, asset loading, memory pressure and battery usage on representative targets. For ML, measure training/inference latency, throughput, memory and quality trade-offs with appropriate hardware and workloads.
- For native/embedded systems, consider timing constraints, resource limits, hardware behavior and worst-case execution where required. Do not infer device performance from desktop simulation alone.

## Observability and operational diagnostics
- Define useful signals for relevant failure modes: structured logs, error rates, latency, throughput, saturation, queue depth, health/readiness and trace correlation. Prefer existing instrumentation and avoid introducing services or excessive telemetry without authorization.
- Use meaningful log levels, stable fields, appropriate sampling and bounded metric cardinality. Avoid logging secrets, personal data, full sensitive payloads or excessive diagnostic output; coordinate retention and access with security/data policies.
- Where alerting is in scope, define actionable conditions, severity, ownership and diagnostic/recovery guidance based on approved objectives. Verify signals and alert behavior in safe environments when required; do not claim monitoring is active without evidence.
- Distinguish liveness, readiness and dependency health; avoid exposing sensitive internals or making health probes themselves a source of overload. Consider observability overhead and behavior during partial failures.

## Verification and completion
- Compare before/after measurements under equivalent conditions; report actual values, variance, sample sizes, resource impact, regressions and limitations. Verify correctness after optimization and avoid cherry-picking favorable runs.
- Record workload, environment, commands, artifacts, observed metrics and unmet targets in existing evidence records. Do not extrapolate beyond tested scale without clearly labeled assumptions.
- Never fabricate benchmark results, disable safeguards to improve metrics, hide failed runs or equate static inspection with runtime performance. Required performance and operational gates remain open when evidence is missing; continue independent authorized work.
