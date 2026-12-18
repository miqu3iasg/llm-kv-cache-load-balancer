# TASKS

Implementation plan for the KV Cache-Aware LLM Router, organized by milestone. The sources are `overview.md` and `techinical-specification.md`. Anything not stated there is listed under Decisions instead of being assumed.

How to use this file:

- Work milestone by milestone. Each milestone ends in a measurable result, so there is something to show even if work stops there.
- Inside a milestone, work top to bottom. Later sections depend on earlier ones.
- A task is done only when its "Done when" condition, if present, is verified.
- A milestone is closed only when its exit criteria are met. Do not start the next one before that.
- There are no deadlines. Take the time needed to understand each part before moving on. If you get stuck, write down what blocks you in the parking lot file and pick the next task that does not depend on it.
- Proposed defaults are not from the source documents. They exist to unblock work, and each one is revisited when data disagrees. Record every change as a decision record.
- Decisions that are not defaulted below are listed at the start of the milestone that needs them. Resolve them there, not before.
- Target values come only from the source documents. Where a target is missing, a task exists to define it.
- Ideas that appear while working go to the parking lot file, not into the current milestone.

Milestones:

- **M1. Vertical slice.** Proxy with streaming, `random`, `round-robin` and `least-inflight` against three `llama-server` instances. First TTFT numbers.
- **M2. The core.** Fingerprinter, a simple prefix index and `cache-only`. First proof that cache-aware routing reduces TTFT on workload 2.
- **M3. Cache and load.** Load tracker, admission basics and `cache-and-load`. The hotspot chart on workload 3.
- **M4. Resilience.** Health lifecycle, retries, cancellation, `429` and `503`, fault injection and workload 5.
- **M5. Hardening and results.** Radix tree, concurrency tests, full observability, the full benchmark matrix, documentation and final acceptance.

## Proposed defaults

Defaults for decisions that would otherwise block M1 or M2. Confirm or change each one now, in one pass, and record the answer in the documentation.

- [ ] Build tool and coverage tool: Maven with a multi-module layout (domain as its own module) and JaCoCo for domain-only coverage. Module dependencies enforce the domain boundary.
- [ ] Trailing partial block: ignored. Only full 256-byte blocks are hashed, matched and recorded. The cost is at most 255 bytes of unmatched prefix.
- [ ] Canonical form: tool definitions, tool choice and response format first, then the messages in order. Each message includes role and content. A content value given as a plain string and as an array of text parts is normalized to the same bytes. Sampling parameters, `stream`, `max_tokens` and `stop` are excluded. This keeps the serialization prefix-stable.
- [ ] Non-streaming requests: benchmark workloads use streaming only. A non-streaming request is relayed as a single body, and its load transition and index write happen when the backend response arrives. Revisit in M4.
- [ ] Request validation: `messages` is a non-empty array, maximum body size 4 MiB, malformed JSON or missing fields return `400`, an oversized body returns `413`, and the error body is `{"error": {"message": ..., "type": ...}}` without any prompt content.
- [ ] Per-backend block budget: start from (context size in tokens x slots x 4 bytes per token) / 256 as an upper bound, and calibrate it in M5.
- [ ] Burst before first token: accepted as intended behavior and documented under Limitations.
- [ ] Router restart: the index is lost and the backend caches survive. Accepted and documented under Limitations.
- [ ] Policy list: `random` exists only as a benchmark baseline. The overview's four strategies are the product policies.
- [ ] Target scope: the policy under test is `cache-and-load`, the baseline is `round-robin` for all targets, throughput means completed requests per second at a fixed concurrency, and TTFT is measured client side with router-side TTFT as a cross-check.
- [ ] Circuit breaker versus lifecycle: the four-state lifecycle is the single source of truth. A Resilience4j breaker is dropped from v1 unless M4 shows a need.
- [ ] Core allocation: record the number of CPU cores available and split them between the three backends, the router and the load generator before the first benchmark.

## M1. Vertical slice

Goal: a working proxy with the three baseline policies, so TTFT can be measured through the router.

Exit criteria:

- `round-robin` and `least-inflight` run through the router against three real `llama-server` instances with streaming intact.
- Client-side TTFT is measured with k6 for both policies.
- Proxy overhead p99 is measured with the fake backend.
- The build and unit tests run in CI.

### Project setup

- [x] Create the repository with Java 25 and Spring Boot 4 using Spring MVC, with virtual threads enabled for request handling.
- [x] Configure the build tool and the coverage tool that can report domain-only coverage, as chosen in Proposed defaults.
- [x] Create the package layout: domain, application, adapter in, adapter out.
- [x] Make the domain module free of Spring, HTTP and llama.cpp dependencies, enforced by build structure or an automated check. Done when adding a framework import to the domain fails the build.
- [x] Add the dependencies needed now: `java.net.http.HttpClient` (JDK), Micrometer and JUnit 5. Add the others in the milestone that needs them.
- [ ] Define typed configuration properties for the tunables used in this milestone (routing policy, backend list, timeouts). Validate them at startup and fail fast on invalid values. Extend this in each later milestone.
- [ ] Define the ports owned by the application layer: backend client, clock, metrics. Use an injectable clock so TTL and timeouts are testable.
- [x] Create a parking lot file for ideas that appear during the work.
- [ ] GitHub Actions workflow running build and unit tests on every push and pull request. Done when a push triggers the workflow and a failing test fails it.

### Local environment

- [ ] Record the number of CPU cores available and decide the allocation between backends, router and load generator, as decided in Proposed defaults.
- [ ] Write a Docker Compose file with three `llama-server` instances running Qwen2.5-0.5B-Instruct Q4 on CPU, each pinned to dedicated CPUs with `cpuset`, with `--parallel` set.
- [ ] Fix and record the llama.cpp in-RAM prompt cache configuration for all backends.
- [ ] Add the router to the Compose file. Done when one command starts the backends and the router. The metrics and tracing stack is added in M5.
- [ ] Document how to obtain the model file and how the backends mount it.
- [ ] Write a smoke script that sends the same long prompt twice directly to one backend with `cache_prompt: true` and confirms the second response reports reused prompt tokens. Done when the field used for `router.cache.reused_tokens` is identified and confirmed for both streaming and non-streaming responses.
- [ ] Capture real `llama-server` streaming and non-streaming responses, including the final chunk with timings, and the `/health` responses in healthy, loading and failing states. Keep them as fixtures for the fake backend and contract tests.

### Test tooling

- [ ] Build a fake backend that mimics `llama-server` streaming, non-streaming, timing fields and `/health`, with controllable first-token latency and inter-token latency. It runs in-process for tests and as a container for the stack. Failure injection and disconnect observation are added in M4.
- [ ] Make the fake backend's output depend only on the prompt, so correctness comparisons are meaningful.

### Inbound adapter

- [ ] Expose `POST /v1/chat/completions` with and without SSE (`stream: true`).
- [ ] Validate the payload using the validation rules from Proposed defaults and return clear client errors.
- [ ] Enforce the request size limit and validation rules before any work is done.
- [ ] Generate a `requestId` per request and put it in the logging context.
- [ ] Relay each SSE event to the client as it arrives, flushing per event, with no response buffering at any layer (including compression or servlet buffering). Done when a slow fake backend emits tokens at intervals and the client sees each one at that cadence.
- [ ] Relay non-streaming responses as a single body.

### Backend client

- [ ] Implement `LlamaServerClient` with `java.net.http.HttpClient`, streaming the response body without buffering.
- [ ] Forward the request with `cache_prompt: true`.
- [ ] Detect the first token event in the stream to drive TTFT measurement.
- [ ] Apply the connect timeout.

### Routing policies

- [ ] Define the routing policy interface (Strategy) taking an immutable snapshot of candidates, prefix match counts and load, and returning a selection or a rejection reason.
- [ ] Implement candidate eligibility for this milestone: every configured backend is eligible. Health-based eligibility is added in M4.
- [ ] Implement `random`.
- [ ] Implement `round-robin`.
- [ ] Expose the in-flight request count per backend for the `least-inflight` policy. This is a simple counter now, and the Load tracker replaces it in M3.
- [ ] Implement `least-inflight`, using the in-flight count.
- [ ] Select the active policy from configuration and make the choice visible in metrics labels.
- [ ] Record `router.decision.duration` labeled by policy.

### Request flow

- [ ] Implement `RouteRequestUseCase` for this milestone: validate, generate `requestId`, policy decision, forward, relay, release in `finally`. Fingerprinting, index lookup and the index write are added in M2.

### Observability

- [ ] Emit `router.ttft` labeled by policy and backend.
- [ ] Emit `router.request.duration` labeled by policy, backend and outcome.
- [ ] Write structured logs with `requestId` on every line.
- [ ] Expose metrics for Prometheus on an endpoint. The Prometheus server comes in M5.

### Tests

- [ ] Policies: `least-inflight` picks the least loaded, `round-robin` rotates, `random` only picks configured backends.
- [ ] Integration: streaming, where the client receives events in order and sees the first event before the fake backend finishes generating.
- [ ] Integration: non-streaming, where the body is relayed intact.
- [ ] Integration: the upstream request carries `cache_prompt: true`.
- [ ] Integration: policy selection, where `random`, `round-robin` and `least-inflight` can be selected through configuration and route as expected.
- [ ] Integration: malformed JSON, missing fields and an oversized body are rejected before any backend is contacted.
- [ ] Contract: verify the router's `POST /v1/chat/completions` response framing for streaming and non-streaming, including the SSE event format and stream terminator, matches what the backend sends.
- [ ] Contract: run the same backend contract suite against the fake backend and a real `llama-server`, so the fake is proven faithful.

### Benchmark harness

- [ ] Write a k6 script with a fixed seed for workload 4 (fully random prompts), which needs no dataset and serves as the control.
- [ ] Automate switching the routing policy between runs.
- [ ] Collect client-side TTFT, throughput and errors for every run, keeping raw data.
- [ ] Measure total proxy overhead p99 with the fake backend by comparing latency through the router against direct access at the agreed concurrency.

### Documentation

- [ ] README: what the router does and why, and quick start with Docker Compose.
- [ ] API: the supported endpoint, streaming behavior and the validation errors.
- [ ] Decision records for the Proposed defaults.

### Target metrics

- [ ] Total proxy overhead under 10 ms at p99, measured with the fake backend. This is a first reading, and the final one is taken in M5.

## M2. The core

Goal: prove that routing by cached prefix reduces TTFT on a workload with long shared prefixes.

Exit criteria:

- `cache-only` runs on workload 2 against `round-robin` with at least 3 repetitions.
- `router.cache.reused_tokens` is reported from the backend timing data.
- The index prediction is compared with the backend-reported reuse.
- The multi-turn end-to-end scenario passes on the real stack.

Gate: if TTFT p50 with `cache-only` is not at least 20% lower than `round-robin` on workload 2, stop and investigate before starting M3. Check, in this order: prompt length in tokens, the llama.cpp cache configuration and slot count, and the gap between 256-byte blocks and real token prefixes.

### Decisions to resolve in this milestone

- [ ] Workload 2 parameters: Zipf exponent, request volume and concurrency. Choose, then record with the results.
- [ ] Prompt token counts: resolve where they come from (the backend timing data is the first candidate) so the cache hit rate can be computed.
- [ ] Record the target scope assumptions from Proposed defaults next to the first benchmark results.

### Workload data

- [ ] Generate 20 long documents of several thousand tokens each, with a fixed seed, and a question set per document.
- [ ] Write the Zipf sampler over the documents with a fixed seed.
- [ ] Verify prompt lengths in tokens using the backend-reported prompt token count. Done when every generated prompt is at least as long as the length chosen for the benchmark.

### Fingerprinter

- [ ] Implement canonical serialization that preserves message order and includes roles, content and every field settled in the canonical form decision, including tool definitions.
- [ ] Exclude sampling parameters (`temperature`, `top_p`, `seed`) from the canonical form.
- [ ] Make the serialization prefix-stable: appending a message must leave the bytes of earlier messages unchanged, so a growing conversation shares hashes with its earlier turns. Done when a prompt with one extra trailing message shares all earlier block hashes.
- [ ] Split the canonical bytes into 256-byte blocks and handle the trailing partial block as decided.
- [ ] Add hash4j (XXH3) and compute chained hashes `h[i] = xxh3(h[i-1] || block[i])`, returning the ordered hash sequence with the block count.
- [ ] Keep the hot path free of tokenization and avoid retaining prompt text after hashing.

### Prefix index

- [ ] Define the `PrefixIndex` port and implement it with a simple map from chained hash to the set of backends and a last access time. The radix tree replaces it in M5 behind the same port.
- [ ] Implement lookup returning, per backend, the number of consecutive known blocks from the start of the sequence.
- [ ] Implement record(backend, hash sequence), called on the first token of a response.
- [ ] Enforce a per-backend block budget with LRU eviction. Done when inserting beyond the budget evicts the least recently used entries for that backend only.
- [ ] Add TTL eviction using the injectable clock. Done when entries older than the TTL are no longer returned.
- [ ] Count evictions by reason (budget, TTL, invalidation) for `router.index.evictions`.
- [ ] Set the per-backend block budget from the default in Proposed defaults.
- [ ] Never store prompt text in the index, only hashes.

### Routing policies

- [ ] Implement `cache-only`, choosing the eligible backend with the most cached blocks and ignoring load.

### Request flow

- [ ] Extend `RouteRequestUseCase`: fingerprint, index lookup, policy decision, forward, relay, record on first token, release in `finally`.
- [ ] Record the prefix in the index for the backend that actually produced the first token, and only then.

### Backend client

- [ ] Detect the first token event in the stream to drive the index write.
- [ ] Read the reused-token count from the timing data in the response, without altering the bytes relayed to the client. Done when the relayed stream is byte-identical to the backend stream.

### Observability

- [ ] Emit `router.cache.reused_tokens` labeled by backend from the backend-reported timing data, independent of the index prediction.
- [ ] Emit total prompt tokens so the cache hit rate (reused tokens divided by prompt tokens) can be computed.
- [ ] Emit `router.index.size` per backend and `router.index.evictions` per reason.
- [ ] Ensure no prompt content appears in logs, metrics or exception messages. Only hashes and identifiers are allowed.
- [ ] Compare, per request, the number of tokens the index predicted as cached with the number the backend reported, and report the gap. This measures how well 256-byte blocks approximate token prefixes.

### Unit tests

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
- [ ] Policies: `cache-only` ignores load.

### Property-based tests

- [ ] Add jqwik. Fingerprinter: for random message lists, hashes are deterministic, and any message list that extends another shares its hashes.

### Integration tests

- [ ] Index false positives: poison the index so it believes a backend holds a prefix it does not, and verify the response content is identical to the unpoisoned case and only latency differs. Run it with the fake backend, and against a real `llama-server` with deterministic sampling, recording any divergence as a finding.

### Contract tests

- [ ] Verify the timing fields used for reused-token accounting appear in both streaming and non-streaming responses of the pinned `llama-server` version, and fail loudly if they are missing.

### End-to-end tests

- [ ] On the real stack, a multi-turn conversation: the second request goes to the same backend as the first, its TTFT is lower, and `router.cache.reused_tokens` is above zero (the Ana scenario in the overview).

### Benchmark harness

- [ ] Write the k6 script for workload 2 (questions over 20 long documents with Zipf popularity) with a fixed seed.
- [ ] Reset caches between runs: restart or clear the backends and clear the router index.
- [ ] Run each `llama-server` on dedicated CPUs with the cache configuration fixed and recorded.
- [ ] Collect client-side TTFT, throughput, errors, per-backend work, and reused-token and prompt-token counts for every run, keeping raw data.
- [ ] Scrape the router metrics endpoint at the end of each run and store the result with the raw data. This replaces a Prometheus server until M5.
- [ ] Write a first analysis script that reports medians and spread per policy and the comparison against `round-robin`.
- [ ] Run `round-robin` and `cache-only` on workload 2 with at least 3 repetitions each, and record the parameters with the results.

### Documentation

- [ ] Routing policies: the policies available so far.
- [ ] Limitations: approximate index, byte blocks approximating tokens, index lost on restart, burst-before-first-token behavior.
- [ ] Decision records for the decisions resolved in this milestone.

### Target metrics

First readings with `cache-only`. The final measurement uses `cache-and-load` in M5.

- [ ] TTFT p50 on workload 2 compared with `round-robin`, using client-side TTFT across at least 3 repetitions.
- [ ] Cache hit rate (reused tokens divided by prompt tokens) on workload 2, from `router.cache.reused_tokens`.

## M3. Cache and load

Goal: show the hotspot that `cache-only` creates and that `cache-and-load` removes. This is the main chart of the README.

Exit criteria:

- `cache-and-load` is implemented with tuned `α`, `β` and `γ`, recorded with the runs used to tune them.
- Workload 3 shows `cache-only` concentrating load on one backend and `cache-and-load` staying balanced.
- Workload 4 shows no meaningful gain for any policy.

### Decisions to resolve in this milestone

- [ ] Cost units: `remainingPrefill` is counted in 256-byte blocks, while `pendingPrefill` and `activeDecodes` have no stated unit. Define a common unit or normalization and the default `α`, `β`, `γ` values. A starting point is to count everything in blocks and let `γ` express how many blocks of prefill one active decode is worth.
- [ ] Power of two choices: define how it is applied as a tie-breaker (how many candidates are sampled and when it replaces plain argmin).
- [ ] Define how per-backend load is counted so the most-to-least-used backend ratio is computed consistently.
- [ ] Workload parameters for workload 1 (conversation count and turn count) and workload 3 (request volume and concurrency).

### Load tracker

- [ ] Track per backend the estimated pending prefill work and the number of requests in decode.
- [ ] Reserve load at decision time, move it from prefill to decode on the first token (or the equivalent trigger for non-streaming requests), and release it on completion, error or cancellation.
- [ ] Model each reservation as a small state machine (reserved, decoding, released) with atomic transitions, so every transition is idempotent. Done when a duplicate release or a late transition after release changes nothing.
- [ ] Keep the in-flight request count per backend available for the `least-inflight` policy, now backed by the tracker.
- [ ] Guarantee counters can never go negative.

### Admission controller

- [ ] Implement a per-backend semaphore sized to the backend slot count (`--parallel`).
- [ ] Implement a bounded global queue with per-request deadlines.
- [ ] Reserve slot and load atomically. If the reservation fails because another request took the slot, recompute the selection.

### Routing policies

- [ ] Implement `cache-and-load` with `cost(b) = α * remainingPrefill(b) + β * pendingPrefill(b) + γ * activeDecodes(b)` and argmin over eligible backends, with `α`, `β`, `γ` configurable.
- [ ] Apply power of two choices tie-breaking as decided, so concurrent requests do not herd onto one backend.
- [ ] Make candidate eligibility require a free slot.

### Request flow

- [ ] Extend `RouteRequestUseCase`: load snapshot, atomic reservation, and release of the reservation in `finally` on every exit path.

### Observability

- [ ] Emit per-backend work counters so the load distribution can be read from the end-of-run metrics scrape.

### Unit tests

- [ ] Load tracker: reserve, transition and release arithmetic is correct for prefill and decode counters.
- [ ] Load tracker: double release, release before transition and transition after release are no-ops.
- [ ] Policies: `cache-and-load` picks the cache holder when idle, picks a cold idle backend when the cache holder is heavily loaded, and the switch point moves as `α`, `β`, `γ` change.
- [ ] Policies: with no cache information, `cache-and-load` decides by load alone.
- [ ] Admission: slot limit, queue bound and deadline expiry.
- [ ] Admission: a failed atomic reservation triggers recomputation and never over-commits a slot.

### Property-based tests

- [ ] Load tracker: for random interleavings of reserve, transition and release, counters never go negative and return to zero when every reservation is released.
- [ ] Policies: for random backend states and loads, the selection is always an eligible backend or a rejection.

### Concurrency tests

- [ ] Herding test: many concurrent requests with an identical prefix arrive while backends are equally loaded, and are spread across backends instead of all going to one.

### Integration tests

- [ ] Policy selection: every policy can be selected through configuration and routes as expected.

### End-to-end tests

- [ ] Spike: tens of concurrent requests sharing a long prefix first concentrate on the cache holder and then spill to a second backend, which then records the prefix. A third backend joins when load keeps growing.

### Benchmark harness

- [ ] Write the k6 scripts with a fixed seed for workload 1 (multi-turn chat with growing history) and workload 3 (a single shared system prompt).
- [ ] Parameterize each workload with the values chosen in Decisions and record them with the results.
- [ ] Tune `α`, `β`, `γ` on runs separate from the final measured runs, and record the chosen values.
- [ ] Run `round-robin`, `least-inflight`, `cache-only` and `cache-and-load` on workloads 2, 3 and 4 with at least 3 repetitions each.
- [ ] Extend the analysis script with the per-backend load ratio and a chart of work per backend over time.
- [ ] Confirm expected shapes: workload 4 shows no meaningful gain for any policy, and on workload 3 `cache-only` shows the hotspot while `cache-and-load` stays balanced.

### Documentation

- [ ] Routing policies: the cost function, `α`, `β`, `γ` and their tuning.
- [ ] Configuration reference for the settings added so far, with defaults and the reasoning for them.
- [ ] Decision records for the decisions resolved in this milestone.

### Target metrics

- [ ] Load ratio between the most and least used backend under 2x on workload 3.
- [ ] TTFT p50 regression under 5% on workload 4 relative to the baseline.
- [ ] Re-measure the TTFT p50, TTFT p95, throughput and cache hit rate targets on workload 2 with `cache-and-load`.

## M4. Resilience

Goal: the router behaves correctly when backends are slow, die, restart or saturate, and when clients leave.

Exit criteria:

- A backend killed under load receives no traffic in under 3 s, measured on workload 5.
- Every failure case in the failure semantics has an integration test.
- Cancellation stops generation on the real backend.
- Reservations return to zero after every exit path.

### Decisions to resolve in this milestone

- [ ] Health and admission parameters: probe interval, N (failures to `DOWN`), M (successes to `HEALTHY`), size of the limited traffic share in `RECOVERING`, queue size, queue deadline, first-token timeout, overall request deadline, retry limit after connection refusal, wait-time estimation method and `Retry-After` computation. The combination of probe interval, N and passive detection must satisfy the dead-backend target of under 3 s.
- [ ] Mid-stream error event: define the exact SSE error payload sent to the client when a backend dies after bytes were sent.
- [ ] Non-streaming requests: confirm or change the trigger decided in Proposed defaults.
- [ ] Circuit breaker versus lifecycle: confirm that the lifecycle stays the single source of truth.
- [ ] Workload 5 parameters: the kill time and the concurrency level.

### Test tooling

- [ ] Extend the fake backend with failure injection and the ability to observe client disconnects.
- [ ] Set up Toxiproxy in front of the backends for fault injection in integration tests.
- [ ] Set up Testcontainers for the stack, including a real `llama-server` variant.

### Backend health and lifecycle

- [ ] Implement the four-state lifecycle (`HEALTHY`, `SUSPECT`, `DOWN`, `RECOVERING`) with the exact transitions from the spec.
- [ ] Implement the health prober polling each backend's `/health` at a fixed interval.
- [ ] Combine probe results with passive error detection from live requests (connection refused, `5xx`, first-token timeout, mid-stream failure).
- [ ] Implement O(1) per-backend invalidation in the index with an epoch counter, ignore stale-epoch entries during lookup and clean them lazily.
- [ ] On entering `DOWN`, invalidate that backend's index entries through the epoch counter.
- [ ] Limit traffic to a `RECOVERING` backend and promote it after M successes. A single failure returns it to `DOWN`.
- [ ] Treat a reintegrated backend as having an empty cache.
- [ ] Publish `router.backend.state` per backend and state.

### Routing policies

- [ ] Implement full candidate eligibility: `HEALTHY` backends with a free slot; `SUSPECT` backends only if no healthy backend has capacity; `RECOVERING` backends only within their limited share; `DOWN` never.
- [ ] Make `round-robin` skip ineligible backends.

### Admission controller

- [ ] Reject early when the estimated wait exceeds the deadline.
- [ ] Return `429` with a `Retry-After` header when all backends are saturated and the request cannot be queued or would wait too long.
- [ ] Return `503` when all backends are down.
- [ ] Publish `router.queue.depth` and count rejections by reason.

### Backend client

- [ ] Apply the first-token timeout using the decided value.
- [ ] Expose an abort operation that closes the upstream request promptly.

### Request flow

- [ ] Ensure a retried request reserves load on the new backend and fully releases the old reservation.
- [ ] A failed or retried attempt must not write the index.
- [ ] Guarantee the reservation is released on completion, error, timeout and cancellation. Done when every exit path is covered by a test.

### Inbound adapter

- [ ] Map failures to status codes: `429` with `Retry-After`, `503` for all backends down, and a defined status for exhausted retries.
- [ ] Put the trace context in the request logging context.

### Failure handling and cancellation

- [ ] Track whether any byte has been sent to the client and use it to gate retries.
- [ ] Connection refused: mark the backend `SUSPECT` and retry on the next best backend, respecting the decided retry limit.
- [ ] `5xx` after connecting and before the first byte: retry once on another backend.
- [ ] First-token timeout: abort the upstream request and retry if the deadline allows.
- [ ] Mid-stream backend failure: terminate the client stream with the SSE error event, do not retry, and record a passive failure.
- [ ] Client disconnect at any point: abort the upstream request, release the reservation and make no index write if the first token was not reached.
- [ ] Exclude backends that already failed this request from the retry selection.
- [ ] Make a slow client apply backpressure to the upstream read so the response is never accumulated in memory.

### Unit tests

- [ ] Prefix index: invalidation makes lookups return zero immediately, re-recording after invalidation works and lazy cleanup frees the memory.
- [ ] Policies: `round-robin` skips unhealthy backends.
- [ ] Policies: `DOWN` backends are never chosen, `SUSPECT` only when no healthy backend has capacity, no eligible backend produces a rejection.
- [ ] Admission: early rejection on estimated wait, `Retry-After` present on `429`, `503` when all are down.
- [ ] Health lifecycle: every transition in the four-state machine, N and M thresholds, a failure in `RECOVERING` returning to `DOWN`, and a success in `SUSPECT` returning to `HEALTHY`.
- [ ] Use case: with fakes for every port, verify step ordering and that the reservation is released on success, error, timeout, retry and cancellation.

### Integration tests

- [ ] Cancellation: after a client disconnect mid-stream, the fake backend observes the closed connection within a bounded time and the load tracker returns to zero.
- [ ] Retry: a `5xx` before the first byte is retried once on another backend and the client sees a single successful response.
- [ ] No retry: a failure after the first byte produces the SSE error event and exactly one upstream attempt.
- [ ] Connection refused marks the backend `SUSPECT` and the request succeeds on another backend.
- [ ] First-token timeout aborts the upstream request and retries when the deadline allows, and fails cleanly when it does not.
- [ ] Saturation: when all slots and the queue are full, the router returns `429` with `Retry-After`. When all backends are down, it returns `503`.
- [ ] Health: a killed backend moves to `DOWN`, its index entries are invalidated, and after it returns it passes through `RECOVERING` to `HEALTHY`.

### Contract tests

- [ ] Verify how real `llama-server` reports health during model loading and failure, and that the prober interprets each correctly.

### Fault injection tests

- [ ] Slow backend (latency toxic): traffic shifts away from it under `cache-and-load`, and the first-token timeout path triggers when latency exceeds the limit.
- [ ] Connection cut mid-stream: the client receives the SSE error event, the reservation is released, and the backend is marked down or suspect according to the lifecycle.
- [ ] Connection cut before the first byte: the request is retried and succeeds on another backend.
- [ ] Backend restart: its index entries are invalidated, no stale predictions remain, and it returns through `RECOVERING`.
- [ ] All backends unreachable: the router returns `503` and recovers without a restart once any backend returns.
- [ ] Time from backend death to the router sending it no traffic is measured and compared with the 3 s target.

### End-to-end tests

- [ ] Failure: stopping a real backend under load leaves other requests succeeding and the dead backend receiving no traffic.
- [ ] Cancellation: aborting a long generation through the router stops generation on the real backend.

### Benchmark harness

- [ ] Write the k6 script with a fixed seed for workload 5 (a backend killed under load), with the kill time chosen in Decisions.
- [ ] Run workload 5 for every policy with at least 3 repetitions each, and record errors and availability during the kill.

### Documentation

- [ ] Backend lifecycle: the four states and transitions with the configured thresholds.
- [ ] Failure semantics: what happens at each stage of a request when a failure occurs.
- [ ] API: every error response (`429` with `Retry-After`, `503`, the SSE error event).
- [ ] Decision records for the decisions resolved in this milestone.

### Target metrics

- [ ] Routing to a dead backend stops in under 3 s, measured from the kill time in workload 5 and the fault injection test.

## M5. Hardening and results

Goal: replace the simple pieces with the final ones, prove the concurrency claims, run the full benchmark, and make the project reproducible by someone else.

Exit criteria:

- Every item in Target metrics is met, or the miss is reported with data and an explicit decision.
- The full matrix of five workloads against five policies has run with at least 5 repetitions each.
- Final acceptance is checked.

### Decisions to resolve in this milestone

- [ ] Missing targets: define values for index memory bound, router CPU and memory, error rate and availability during the backend-kill workload, and the soak duration. Each target is established by measuring and agreeing a value, not by guessing.
- [ ] Per-backend block budget: calibrate it from the `llama-server` configuration (context size, `--parallel` slots, in-RAM prompt cache) and decide whether per-slot caches change what "backend has this prefix" means.
- [ ] Circuit breaker: confirm that it stays out of v1, or integrate it with the lifecycle as the only source of truth.
- [ ] Decide which performance checks run in CI and which remain manual because they need dedicated CPUs.
- [ ] Concurrency level and hardware for the router overhead targets.

### Prefix index

- [ ] Implement a radix tree keyed by hash sequence behind the `PrefixIndex` port, where each node stores the set of backends likely to have that prefix and a last access time. Done when the full prefix index unit test suite passes against both implementations.
- [ ] Make reads lock-free and writes use fine-grained locking per subtree.
- [ ] Calibrate the per-backend block budget from the `llama-server` cache configuration, as decided.
- [ ] Bound total index memory with a configurable limit. Done when memory stays below the limit under sustained inserts of unique sequences.
- [ ] Ensure the index stores hashes only.

### Backend health and lifecycle

- [ ] If the decision is to integrate a Resilience4j circuit breaker per backend, do it without creating a second source of truth for state.

### Observability

- [ ] Emit a trace per request with spans for fingerprinting, index lookup, admission, upstream prefill and upstream decode.
- [ ] Emit `router.inter_token_latency` labeled by policy and backend.
- [ ] Add Prometheus, Tempo and Grafana to the Compose file. Done when one command starts the whole stack.
- [ ] Expose metrics for Prometheus and send traces to Tempo.
- [ ] Build a Grafana dashboard showing TTFT, cache reuse share, work per backend, backend states, queue depth, rejections and index size. This is the live view the overview describes.
- [ ] Add a check that every metric named in the spec exists and carries the specified labels.
- [ ] Write structured logs with trace context on every line.

### Security and privacy

- [ ] Ensure no prompt content appears in logs, traces, metrics or exception messages, including error paths and validation failures. Only hashes and identifiers are allowed.
- [ ] Keep metric labels to bounded sets (policy, backend, outcome, reason, state) and never use `requestId` or hashes as labels.
- [ ] Document that the hash is non-cryptographic by design and that a collision or false positive costs only latency.
- [ ] Document that authentication, multiple models and router high availability are out of scope.

### Test tooling

- [ ] Add jcstress and JMH to the test dependencies, and Resilience4j only if the circuit breaker decision requires it.

### Property-based tests

- [ ] Radix tree against a naive implementation with the same budget, LRU and TTL semantics: for random sequences of record, lookup, evict and invalidate operations, every lookup result is identical.

### Concurrency tests

- [ ] jcstress: two concurrent reservations for the last free slot, exactly one succeeds.
- [ ] jcstress: a cancellation racing with a completion releases the reservation exactly once.
- [ ] jcstress: a first-token transition racing with a release leaves consistent counters.
- [ ] jcstress: concurrent index writes on shared subtrees with concurrent reads never fail or return torn results, and all non-evicted writes are visible afterwards.
- [ ] jcstress: invalidation racing with a record never leaves a stale-epoch entry visible to lookups.

### Integration tests

- [ ] Privacy: send a request containing a unique marker string and verify the marker appears in no log line, trace attribute or metric.

### End-to-end tests

- [ ] Dashboard: every panel shows live data during these runs.

### Performance and stress tests

- [ ] JMH benchmarks for fingerprinting at representative prompt sizes (including the long-document sizes of workload 2), index lookup on a full index, policy cost computation, and the whole decision path.
- [ ] Measure decision latency p99 under concurrent load from `router.decision.duration`, since JMH averages do not show p99.
- [ ] Re-measure total proxy overhead p99 with the fake backend at the agreed concurrency.
- [ ] Profile with JFR under load and fix any hot spots, excess allocation or pinning of virtual threads.
- [ ] Stress with concurrency far above total slots plus queue capacity: verify `429` behavior, no memory growth, no thread leaks, and load counters back at zero afterwards.
- [ ] Soak run for the agreed duration: index memory stays bounded and no reservation, connection or thread leaks appear.
- [ ] Record router CPU and memory during benchmark runs to establish the missing targets.

### Benchmark harness

- [ ] Automate the full matrix of five workloads against five policies with at least 5 repetitions each (at least 125 runs).
- [ ] Re-run the matrix once after any change to `α`, `β`, `γ` or the cache configuration, and keep the earlier results.
- [ ] Extend the analysis script to report medians and spread per policy for every workload, and the comparison against `round-robin`.
- [ ] Keep raw data, the seeds, the hardware description and the fixed cache configuration with the results report.

### Documentation

- [ ] README: add the architecture diagram.
- [ ] Configuration reference: every setting with its default and the reasoning for it.
- [ ] Limitations: approximate index, byte blocks approximating tokens, index lost on restart, burst-before-first-token behavior, single router instance and the out-of-scope list.
- [ ] Observability guide: metrics catalog with labels, trace spans, dashboard panels.
- [ ] Benchmark guide: how to reproduce every run, hardware used, fixed cache configuration and seeds, and the results report with comparison against targets.
- [ ] Decision records for each item resolved under Decisions.

### Continuous integration

- [ ] Run property-based and integration tests (with Testcontainers) on every push and pull request.
- [ ] Enforce the domain coverage gate of 85% in CI.
- [ ] Run jcstress tests in CI or a scheduled job.
- [ ] Run the performance checks chosen in Decisions, such as a JMH smoke run.

### Target metrics

Targets come from the specification. Each one is validated with the benchmark harness or tests above.

- [ ] TTFT p50 at least 50% lower than `round-robin` on workload 2. Measure with client-side TTFT across at least 5 repetitions.
- [ ] TTFT p95 at least 30% lower than `round-robin` on workload 2. Same method.
- [ ] Throughput at least 25% higher than `round-robin` on workload 2, using the throughput definition from Proposed defaults.
- [ ] Cache hit rate (reused tokens divided by prompt tokens) of at least 70% on workload 2, from `router.cache.reused_tokens`.
- [ ] Load ratio between the most and least used backend under 2x on workload 3.
- [ ] TTFT p50 regression under 5% on workload 4 relative to the baseline.
- [ ] Routing decision under 2 ms at p99.
- [ ] Total proxy overhead under 10 ms at p99, measured with the fake backend.
- [ ] Routing to a dead backend stops in under 3 s, measured from the kill time in workload 5 and the fault injection test.
- [ ] Domain test coverage at least 85%.
- [ ] Confirm expected shapes: workload 4 shows no meaningful gain for any policy, and on workload 3 `cache-only` shows the hotspot while `cache-and-load` stays balanced.
- [ ] Establish and record values for the missing targets (index memory bound, router CPU and memory, error rate and availability under backend loss) from measured data, then verify them.

### Final acceptance

- [ ] Every functional requirement works: all five policies, token-by-token streaming, cancellation propagation, health removal and reintegration, retry only before the first byte, and `429` with `Retry-After` when saturated.
- [ ] Non-functional requirements hold: decision overhead target met, index memory bounded and configurable, no prompt content in logs or index.
- [ ] Every item in Target metrics is met, or the miss is reported with data and an explicit decision.
- [ ] Every test category above passes in CI, with chaos and end-to-end suites passing on the full stack.
- [ ] All Decisions are resolved and documented.
- [ ] A new developer can start the stack, run the tests and reproduce a benchmark run by following the documentation alone.
