# TASKS

Implementation plan for the KV Cache-Aware LLM Router. The sources are `overview.md` and `techinical-specification.md`. Anything not stated there is listed under Open decisions instead of being assumed.

How to use this file:

- Work top to bottom. Later sections depend on earlier ones.
- A task is done only when its "Done when" condition, if present, is verified.
- Items under Open decisions block the tasks that name them. Resolve them early and record each answer in the documentation.
- Target values come only from the source documents. Where a target is missing, a task exists to define it.

## Open decisions

Ambiguities, gaps and inconsistencies found in the source documents. Each one needs an explicit answer before the tasks that depend on it.

- [ ] Cost units: `remainingPrefill` is counted in 256-byte blocks, while `pendingPrefill` and `activeDecodes` have no stated unit. Define a common unit or normalization and the default `α`, `β`, `γ` values. Blocks tasks in Routing policies.
- [ ] Trailing partial block: decide whether a final block shorter than 256 bytes is hashed, padded or ignored, and what that means for prefix matching and for recording. Blocks tasks in Fingerprinter.
- [ ] Canonical form: list exactly which request fields alter the rendered prompt and must be hashed (tool definitions are named; tool choice, response format and others are not). Decide how equivalent content shapes, such as a plain string versus an array of content parts, are normalized. Blocks tasks in Fingerprinter.
- [ ] Non-streaming requests: no first token is observable, yet the first token triggers both the prefill-to-decode transition and the index write. Define the equivalent trigger. Blocks tasks in Load tracker and Use case.
- [ ] Power of two choices: define how it is applied as a tie-breaker (how many candidates are sampled and when it replaces plain argmin). Blocks tasks in Routing policies.
- [ ] Per-backend block budget: define how it is calibrated from the `llama-server` configuration (context size, `--parallel` slots, in-RAM prompt cache) and whether per-slot caches change what "backend has this prefix" means. Blocks tasks in Prefix index.
- [ ] Health and admission parameters: probe interval, N (failures to `DOWN`), M (successes to `HEALTHY`), size of the limited traffic share in `RECOVERING`, queue size, queue deadline, first-token timeout, overall request deadline, retry limit after connection refusal, wait-time estimation method and `Retry-After` computation. The combination of probe interval, N and passive detection must satisfy the dead-backend target of under 3 s.
- [ ] Circuit breaker versus lifecycle: the spec lists both a four-state backend lifecycle and a Resilience4j circuit breaker per backend. Define how they relate (single source of truth for state, or breaker as an input to the lifecycle).
- [ ] Mid-stream error event: define the exact SSE error payload sent to the client when a backend dies after bytes were sent.
- [ ] Request validation: define required fields, maximum body size, rejection status codes and the error body format.
- [ ] Burst before first token: the index is written on the first token, so a burst of identical prompts arriving before any first token sees no cache. Decide whether this is accepted as intended behavior.
- [ ] Router restart: the index is lost on restart while backend caches survive. Decide whether this is accepted and document it.
- [ ] Target scope: the spec does not name the policy under test for each target (assumed `cache-and-load`), the baseline for workloads 3 and 4 (assumed `round-robin` for workload 4), whether throughput means requests or tokens per second, whether TTFT is measured client side or router side, and the concurrency level and hardware for the router overhead targets.
- [ ] Missing targets: define values for index memory bound, router CPU and memory, error rate and availability during the backend-kill workload, and the soak duration. Each target is established by measuring and agreeing a value, not by guessing.
- [ ] Workload parameters not specified: conversation count and turn count for workload 1, Zipf exponent and request volume for workload 2, request volume and concurrency for all workloads, the kill time for workload 5. Choose, then record with the results.
- [ ] Policy list mismatch: the overview describes four strategies, the spec defines five (adds `random`). Confirm `random` exists only as a benchmark baseline.
- [ ] Build tool and coverage tool are not specified. Choose one of each and record it.

## Project setup

- [ ] Create the repository with Java 25 and Spring Boot 4 using Spring MVC, with virtual threads enabled for request handling.
- [ ] Choose and configure the build tool and a coverage tool that can report domain-only coverage.
- [ ] Create the package layout: domain, application, adapter in, adapter out.
- [ ] Make the domain module free of Spring, HTTP and llama.cpp dependencies, enforced by build structure or an automated check. Done when adding a framework import to the domain fails the build.
- [ ] Add dependencies named in the spec: hash4j (XXH3), Resilience4j, Micrometer, OpenTelemetry, `java.net.http.HttpClient` (JDK).
- [ ] Add test dependencies named in the spec: JUnit 5, Testcontainers, Toxiproxy, jqwik, jcstress, JMH.
- [ ] Define typed configuration properties for every tunable named in the spec (routing policy, `α`, `β`, `γ`, backend list, index budgets and TTL, probe interval, thresholds, queue and deadlines). Validate them at startup and fail fast on invalid values.
- [ ] Define the ports owned by the application layer: backend client, health probing, clock, metrics. Use an injectable clock so TTL and timeouts are testable.

## Local environment

- [ ] Write a Docker Compose file with three `llama-server` instances running Qwen2.5-0.5B-Instruct Q4 on CPU, each pinned to dedicated CPUs with `cpuset`, with `--parallel` set.
- [ ] Fix and record the llama.cpp in-RAM prompt cache configuration for all backends.
- [ ] Add the router, Prometheus, Tempo and Grafana to the Compose file. Done when one command starts the whole stack.
- [ ] Document how to obtain the model file and how the backends mount it.
- [ ] Write a smoke script that sends the same long prompt twice directly to one backend with `cache_prompt: true` and confirms the second response reports reused prompt tokens. Done when the field used for `router.cache.reused_tokens` is identified and confirmed for both streaming and non-streaming responses.
- [ ] Capture real `llama-server` streaming and non-streaming responses, including the final chunk with timings, and the `/health` responses in healthy, loading and failing states. Keep them as fixtures for the fake backend and contract tests.

## Fingerprinter

- [ ] Implement canonical serialization that preserves message order and includes roles, content and every field settled in the canonical form decision, including tool definitions.
- [ ] Exclude sampling parameters (`temperature`, `top_p`, `seed`) from the canonical form.
- [ ] Make the serialization prefix-stable: appending a message must leave the bytes of earlier messages unchanged, so a growing conversation shares hashes with its earlier turns. Done when a prompt with one extra trailing message shares all earlier block hashes.
- [ ] Split the canonical bytes into 256-byte blocks and handle the trailing partial block as decided.
- [ ] Compute chained hashes `h[i] = xxh3(h[i-1] || block[i])` with hash4j and return the ordered hash sequence with the block count.
- [ ] Keep the hot path free of tokenization and avoid retaining prompt text after hashing.

## Prefix index

- [ ] Implement a radix tree keyed by hash sequence, where each node stores the set of backends likely to have that prefix and a last access time.
- [ ] Implement lookup returning, per backend, the number of consecutive known blocks from the start of the sequence.
- [ ] Implement record(backend, hash sequence), called on the first token of a response.
- [ ] Make reads lock-free and writes use fine-grained locking per subtree.
- [ ] Enforce a per-backend block budget with LRU eviction. Done when inserting beyond the budget evicts the least recently used entries for that backend only.
- [ ] Add TTL eviction using the injectable clock. Done when entries older than the TTL are no longer returned.
- [ ] Count evictions by reason (budget, TTL, invalidation) for `router.index.evictions`.
- [ ] Implement O(1) per-backend invalidation with an epoch counter, ignore stale-epoch entries during lookup and clean them lazily.
- [ ] Calibrate the per-backend block budget from the `llama-server` cache configuration, as decided.
- [ ] Bound total index memory with a configurable limit. Done when memory stays below the limit under sustained inserts of unique sequences.
- [ ] Never store prompt text in the index, only hashes.

## Load tracker

- [ ] Track per backend the estimated pending prefill work and the number of requests in decode.
- [ ] Reserve load at decision time, move it from prefill to decode on the first token (or the equivalent trigger for non-streaming requests), and release it on completion, error or cancellation.
- [ ] Model each reservation as a small state machine (reserved, decoding, released) with atomic transitions, so every transition is idempotent. Done when a duplicate release or a late transition after release changes nothing.
- [ ] Expose the in-flight request count per backend for the `least-inflight` policy.
- [ ] Guarantee counters can never go negative.

## Admission controller

- [ ] Implement a per-backend semaphore sized to the backend slot count (`--parallel`).
- [ ] Implement a bounded global queue with per-request deadlines.
- [ ] Reject early when the estimated wait exceeds the deadline.
- [ ] Return `429` with a `Retry-After` header when all backends are saturated and the request cannot be queued or would wait too long.
- [ ] Return `503` when all backends are down.
- [ ] Reserve slot and load atomically. If the reservation fails because another request took the slot, recompute the selection.
- [ ] Publish `router.queue.depth` and count rejections by reason.

## Routing policies

- [ ] Define the routing policy interface (Strategy) taking an immutable snapshot of candidates, prefix match counts and load, and returning a selection or a rejection reason.
- [ ] Implement candidate eligibility: `HEALTHY` backends with a free slot; `SUSPECT` backends only if no healthy backend has capacity; `RECOVERING` backends only within their limited share; `DOWN` never.
- [ ] Implement `random`.
- [ ] Implement `round-robin`, skipping ineligible backends.
- [ ] Implement `least-inflight`, using the in-flight count.
- [ ] Implement `cache-only`, choosing the eligible backend with the most cached blocks and ignoring load.
- [ ] Implement `cache-and-load` with `cost(b) = α * remainingPrefill(b) + β * pendingPrefill(b) + γ * activeDecodes(b)` and argmin over eligible backends, with `α`, `β`, `γ` configurable.
- [ ] Apply power of two choices tie-breaking as decided, so concurrent requests do not herd onto one backend.
- [ ] Select the active policy from configuration and make the choice visible in metrics labels.
- [ ] Record `router.decision.duration` labeled by policy.

## Backend health and lifecycle

- [ ] Implement the four-state lifecycle (`HEALTHY`, `SUSPECT`, `DOWN`, `RECOVERING`) with the exact transitions from the spec.
- [ ] Implement the health prober polling each backend's `/health` at a fixed interval.
- [ ] Combine probe results with passive error detection from live requests (connection refused, `5xx`, first-token timeout, mid-stream failure).
- [ ] On entering `DOWN`, invalidate that backend's index entries through the epoch counter.
- [ ] Limit traffic to a `RECOVERING` backend and promote it after M successes. A single failure returns it to `DOWN`.
- [ ] Treat a reintegrated backend as having an empty cache.
- [ ] Integrate a Resilience4j circuit breaker per backend as decided, without creating a second source of truth for state.
- [ ] Publish `router.backend.state` per backend and state.

## Request flow

- [ ] Implement `RouteRequestUseCase` orchestrating: validate, generate `requestId`, fingerprint, index lookup, load snapshot, policy decision, atomic reservation, forward, relay, record on first token, release in `finally`.
- [ ] Record the prefix in the index for the backend that actually produced the first token, and only then. A failed or retried attempt must not write the index.
- [ ] Ensure a retried request reserves load on the new backend and fully releases the old reservation.
- [ ] Guarantee the reservation is released on completion, error, timeout and cancellation. Done when every exit path is covered by a test.

## Inbound adapter

- [ ] Expose `POST /v1/chat/completions` with and without SSE (`stream: true`).
- [ ] Validate the payload using the validation rules decided earlier and return clear client errors.
- [ ] Generate a `requestId` per request and put it in the logging context and trace.
- [ ] Relay each SSE event to the client as it arrives, flushing per event, with no response buffering at any layer (including compression or servlet buffering). Done when a slow fake backend emits tokens at intervals and the client sees each one at that cadence.
- [ ] Relay non-streaming responses as a single body.
- [ ] Map failures to status codes: `429` with `Retry-After`, `503` for all backends down, and a defined status for exhausted retries.

## Backend client

- [ ] Implement `LlamaServerClient` with `java.net.http.HttpClient`, streaming the response body without buffering.
- [ ] Forward the request with `cache_prompt: true`.
- [ ] Detect the first token event in the stream to drive TTFT measurement, the load transition and the index write.
- [ ] Read the reused-token count from the timing data in the response, without altering the bytes relayed to the client. Done when the relayed stream is byte-identical to the backend stream.
- [ ] Apply connect and first-token timeouts using the decided values.
- [ ] Expose an abort operation that closes the upstream request promptly.

## Failure handling and cancellation

- [ ] Track whether any byte has been sent to the client and use it to gate retries.
- [ ] Connection refused: mark the backend `SUSPECT` and retry on the next best backend, respecting the decided retry limit.
- [ ] `5xx` after connecting and before the first byte: retry once on another backend.
- [ ] First-token timeout: abort the upstream request and retry if the deadline allows.
- [ ] Mid-stream backend failure: terminate the client stream with the SSE error event, do not retry, and record a passive failure.
- [ ] Client disconnect at any point: abort the upstream request, release the reservation and make no index write if the first token was not reached.
- [ ] Exclude backends that already failed this request from the retry selection.
- [ ] Make a slow client apply backpressure to the upstream read so the response is never accumulated in memory.

## Security and privacy

- [ ] Ensure no prompt content appears in logs, traces, metrics or exception messages, including error paths and validation failures. Only hashes and identifiers are allowed.
- [ ] Ensure the index stores hashes only.
- [ ] Enforce the request size limit and validation rules before any work is done.
- [ ] Keep metric labels to bounded sets (policy, backend, outcome, reason, state) and never use `requestId` or hashes as labels.
- [ ] Document that the hash is non-cryptographic by design and that a collision or false positive costs only latency.
- [ ] Document that authentication, multiple models and router high availability are out of scope.

## Observability

- [ ] Emit a trace per request with spans for fingerprinting, index lookup, admission, upstream prefill and upstream decode.
- [ ] Emit `router.ttft` labeled by policy and backend.
- [ ] Emit `router.inter_token_latency` labeled by policy and backend.
- [ ] Emit `router.request.duration` labeled by policy, backend and outcome.
- [ ] Emit `router.cache.reused_tokens` labeled by backend from the backend-reported timing data, independent of the index prediction.
- [ ] Emit `router.index.size` per backend and `router.index.evictions` per reason.
- [ ] Emit `router.queue.depth`, `router.requests.rejected` by reason, `router.decision.duration` by policy and `router.backend.state`.
- [ ] Emit total prompt tokens so the cache hit rate (reused tokens divided by prompt tokens) can be computed. Resolve where prompt token counts come from.
- [ ] Write structured logs with `requestId` and trace context on every line.
- [ ] Expose metrics for Prometheus and send traces to Tempo.
- [ ] Build a Grafana dashboard showing TTFT, cache reuse share, work per backend, backend states, queue depth, rejections and index size. This is the live view the overview describes.
- [ ] Add a check that every metric named in the spec exists and carries the specified labels.

## Test tooling

- [ ] Build a fake backend that mimics `llama-server` streaming, non-streaming, timing fields and `/health`, with controllable first-token latency, inter-token latency, failure injection and the ability to observe client disconnects.
- [ ] Make the fake backend's output depend only on the prompt, so correctness comparisons are meaningful.
- [ ] Set up Toxiproxy in front of the backends for fault injection in integration tests.
- [ ] Set up Testcontainers for the stack, including a real `llama-server` variant.

## Unit tests

- [ ] Fingerprinter: identical requests give identical hashes.
- [ ] Fingerprinter: changing one byte in block k changes hashes from k onward and leaves earlier hashes unchanged.
- [ ] Fingerprinter: message order and role changes change the hashes.
- [ ] Fingerprinter: tool definitions change the hashes.
- [ ] Fingerprinter: changing `temperature`, `top_p` or `seed` does not change the hashes.
- [ ] Fingerprinter: appending a message keeps all earlier block hashes.
- [ ] Fingerprinter: empty content, exactly one block, one byte over a block boundary, multibyte characters split across a boundary, and very large prompts.
- [ ] Prefix index: lookup after record returns the full consecutive count for the recording backend and zero for others.
- [ ] Prefix index: a divergence mid-sequence returns only the shared prefix length.
- [ ] Prefix index: two backends holding different prefix depths of the same sequence are reported independently.
- [ ] Prefix index: LRU eviction removes the oldest entries of a backend only, and the budget is never exceeded.
- [ ] Prefix index: TTL expiry using the controlled clock.
- [ ] Prefix index: invalidation makes lookups return zero immediately, re-recording after invalidation works and lazy cleanup frees the memory.
- [ ] Load tracker: reserve, transition and release arithmetic is correct for prefill and decode counters.
- [ ] Load tracker: double release, release before transition and transition after release are no-ops.
- [ ] Policies: `cache-and-load` picks the cache holder when idle, picks a cold idle backend when the cache holder is heavily loaded, and the switch point moves as `α`, `β`, `γ` change.
- [ ] Policies: with no cache information, `cache-and-load` decides by load alone.
- [ ] Policies: `cache-only` ignores load, `least-inflight` picks the least loaded, `round-robin` rotates and skips unhealthy backends, `random` only picks eligible backends.
- [ ] Policies: `DOWN` backends are never chosen, `SUSPECT` only when no healthy backend has capacity, no eligible backend produces a rejection.
- [ ] Admission: slot limit, queue bound, deadline expiry, early rejection on estimated wait, `Retry-After` present on `429`, `503` when all are down.
- [ ] Admission: a failed atomic reservation triggers recomputation and never over-commits a slot.
- [ ] Health lifecycle: every transition in the four-state machine, N and M thresholds, a failure in `RECOVERING` returning to `DOWN`, and a success in `SUSPECT` returning to `HEALTHY`.
- [ ] Use case: with fakes for every port, verify step ordering and that the reservation is released on success, error, timeout, retry and cancellation.
- [ ] Domain code reaches the coverage target (see Target metrics).

## Property-based tests

- [ ] Radix tree against a naive implementation with the same budget, LRU and TTL semantics: for random sequences of record, lookup, evict and invalidate operations, every lookup result is identical.
- [ ] Fingerprinter: for random message lists, hashes are deterministic, and any message list that extends another shares its hashes.
- [ ] Load tracker: for random interleavings of reserve, transition and release, counters never go negative and return to zero when every reservation is released.
- [ ] Policies: for random backend states and loads, the selection is always an eligible backend or a rejection.

## Concurrency tests

- [ ] jcstress: two concurrent reservations for the last free slot, exactly one succeeds.
- [ ] jcstress: a cancellation racing with a completion releases the reservation exactly once.
- [ ] jcstress: a first-token transition racing with a release leaves consistent counters.
- [ ] jcstress: concurrent index writes on shared subtrees with concurrent reads never fail or return torn results, and all non-evicted writes are visible afterwards.
- [ ] jcstress: invalidation racing with a record never leaves a stale-epoch entry visible to lookups.
- [ ] Herding test: many concurrent requests with an identical prefix arrive while backends are equally loaded, and are spread across backends instead of all going to one.

## Integration tests

- [ ] Streaming: the client receives events in order and sees the first event before the fake backend finishes generating.
- [ ] Non-streaming: the body is relayed intact.
- [ ] The upstream request carries `cache_prompt: true`.
- [ ] Cancellation: after a client disconnect mid-stream, the fake backend observes the closed connection within a bounded time and the load tracker returns to zero.
- [ ] Retry: a `5xx` before the first byte is retried once on another backend and the client sees a single successful response.
- [ ] No retry: a failure after the first byte produces the SSE error event and exactly one upstream attempt.
- [ ] Connection refused marks the backend `SUSPECT` and the request succeeds on another backend.
- [ ] First-token timeout aborts the upstream request and retries when the deadline allows, and fails cleanly when it does not.
- [ ] Saturation: when all slots and the queue are full, the router returns `429` with `Retry-After`. When all backends are down, it returns `503`.
- [ ] Health: a killed backend moves to `DOWN`, its index entries are invalidated, and after it returns it passes through `RECOVERING` to `HEALTHY`.
- [ ] Index false positives: poison the index so it believes a backend holds a prefix it does not, and verify the response content is identical to the unpoisoned case and only latency differs. Run it with the fake backend, and against a real `llama-server` with deterministic sampling, recording any divergence as a finding.
- [ ] Policy selection: every policy can be selected through configuration and routes as expected.
- [ ] Privacy: send a request containing a unique marker string and verify the marker appears in no log line, trace attribute or metric.
- [ ] Validation: malformed JSON, missing fields, oversized body and unsupported values are rejected before any backend is contacted.

## Contract tests

- [ ] Verify the router's `POST /v1/chat/completions` response framing for streaming and non-streaming, including the SSE event format and stream terminator, matches what the backend sends.
- [ ] Run the same backend contract suite against the fake backend and a real `llama-server`, so the fake is proven faithful.
- [ ] Verify how real `llama-server` reports health during model loading and failure, and that the prober interprets each correctly.
- [ ] Verify the timing fields used for reused-token accounting appear in both streaming and non-streaming responses of the pinned `llama-server` version, and fail loudly if they are missing.

## Fault injection tests

- [ ] Slow backend (latency toxic): traffic shifts away from it under `cache-and-load`, and the first-token timeout path triggers when latency exceeds the limit.
- [ ] Connection cut mid-stream: the client receives the SSE error event, the reservation is released, and the backend is marked down or suspect according to the lifecycle.
- [ ] Connection cut before the first byte: the request is retried and succeeds on another backend.
- [ ] Backend restart: its index entries are invalidated, no stale predictions remain, and it returns through `RECOVERING`.
- [ ] All backends unreachable: the router returns `503` and recovers without a restart once any backend returns.
- [ ] Time from backend death to the router sending it no traffic is measured and compared with the 3 s target.

## End-to-end tests

- [ ] On the real stack, a multi-turn conversation: the second request goes to the same backend as the first, its TTFT is lower, and `router.cache.reused_tokens` is above zero (the Ana scenario in the overview).
- [ ] Spike: tens of concurrent requests sharing a long prefix first concentrate on the cache holder and then spill to a second backend, which then records the prefix. A third backend joins when load keeps growing.
- [ ] Failure: stopping a real backend under load leaves other requests succeeding and the dead backend receiving no traffic.
- [ ] Cancellation: aborting a long generation through the router stops generation on the real backend.
- [ ] Dashboard: every panel shows live data during these runs.

## Performance and stress tests

- [ ] JMH benchmarks for fingerprinting at representative prompt sizes (including the long-document sizes of workload 2), index lookup on a full index, policy cost computation, and the whole decision path.
- [ ] Measure decision latency p99 under concurrent load from `router.decision.duration`, since JMH averages do not show p99.
- [ ] Measure total proxy overhead p99 with the fake backend by comparing latency through the router against direct access at the agreed concurrency.
- [ ] Profile with JFR under load and fix any hot spots, excess allocation or pinning of virtual threads.
- [ ] Stress with concurrency far above total slots plus queue capacity: verify `429` behavior, no memory growth, no thread leaks, and load counters back at zero afterwards.
- [ ] Soak run for the agreed duration: index memory stays bounded and no reservation, connection or thread leaks appear.
- [ ] Record router CPU and memory during benchmark runs to establish the missing targets.

## Benchmark harness

- [ ] Write k6 scripts with a fixed seed for the five workloads: multi-turn chat with growing history; questions over 20 long documents with Zipf popularity; a single shared system prompt; fully random prompts; and a backend killed under load.
- [ ] Parameterize each workload with the values chosen in Open decisions and record them with the results.
- [ ] Automate switching the routing policy between runs.
- [ ] Reset caches between runs: restart or clear the backends and clear the router index.
- [ ] Run each `llama-server` on dedicated CPUs with the cache configuration fixed and recorded.
- [ ] Automate the full matrix of five workloads against five policies with at least 5 repetitions each (at least 125 runs).
- [ ] Collect client-side TTFT, throughput, errors, per-backend work, and reused-token and prompt-token counts for every run, keeping raw data.
- [ ] Write an analysis script that reports medians and spread per policy and the comparison against `round-robin`.
- [ ] Define how per-backend load is counted so the most-to-least-used backend ratio is computed consistently.
- [ ] Tune `α`, `β`, `γ` on runs separate from the final measured runs, and record the chosen values.

## Target metrics

Targets come from the specification. Each one is validated with the benchmark harness or tests above.

- [ ] TTFT p50 at least 50% lower than `round-robin` on workload 2. Measure with client-side TTFT across at least 5 repetitions.
- [ ] TTFT p95 at least 30% lower than `round-robin` on workload 2. Same method.
- [ ] Throughput at least 25% higher than `round-robin` on workload 2, using the throughput definition from Open decisions.
- [ ] Cache hit rate (reused tokens divided by prompt tokens) of at least 70% on workload 2, from `router.cache.reused_tokens`.
- [ ] Load ratio between the most and least used backend under 2x on workload 3.
- [ ] TTFT p50 regression under 5% on workload 4 relative to the baseline.
- [ ] Routing decision under 2 ms at p99.
- [ ] Total proxy overhead under 10 ms at p99, measured with the fake backend.
- [ ] Routing to a dead backend stops in under 3 s, measured from the kill time in workload 5 and the fault injection test.
- [ ] Domain test coverage at least 85%.
- [ ] Confirm expected shapes: workload 4 shows no meaningful gain for any policy, and on workload 3 `cache-only` shows the hotspot while `cache-and-load` stays balanced.
- [ ] Establish and record values for the missing targets (index memory bound, router CPU and memory, error rate and availability under backend loss) from measured data, then verify them.

## Documentation

- [ ] README: what the router does and why, the architecture diagram, and quick start with Docker Compose.
- [ ] API: the supported endpoint, streaming behavior and every error response (`429` with `Retry-After`, `503`, validation errors, SSE error event).
- [ ] Configuration reference: every setting with its default and the reasoning for it.
- [ ] Routing policies: each policy, the cost function, `α`, `β`, `γ` and their tuning.
- [ ] Backend lifecycle: the four states and transitions with the configured thresholds.
- [ ] Failure semantics: what happens at each stage of a request when a failure occurs.
- [ ] Limitations: approximate index, byte blocks approximating tokens, index lost on restart, burst-before-first-token behavior, single router instance and the out-of-scope list.
- [ ] Observability guide: metrics catalog with labels, trace spans, dashboard panels.
- [ ] Benchmark guide: how to reproduce every run, hardware used, fixed cache configuration and seeds, and the results report with comparison against targets.
- [ ] Decision records for each item resolved under Open decisions.

## Continuous integration

- [ ] GitHub Actions workflow running build, unit, property-based and integration tests (with Testcontainers) on every push and pull request.
- [ ] Enforce the domain coverage gate of 85% in CI.
- [ ] Run jcstress tests in CI or a scheduled job.
- [ ] Decide which performance checks run in CI (for example a JMH smoke run) and which remain manual because they need dedicated CPUs.

## Final acceptance

- [ ] Every functional requirement works: all five policies, token-by-token streaming, cancellation propagation, health removal and reintegration, retry only before the first byte, and `429` with `Retry-After` when saturated.
- [ ] Non-functional requirements hold: decision overhead target met, index memory bounded and configurable, no prompt content in logs or index.
- [ ] Every item in Target metrics is met, or the miss is reported with data and an explicit decision.
- [ ] Every test category above passes in CI, with chaos and end-to-end suites passing on the full stack.
- [ ] All Open decisions are resolved and documented.
- [ ] A new developer can start the stack, run the tests and reproduce a benchmark run by following the documentation alone.
