# KV Cache-Aware LLM Router: Technical Specification

## Scope and requirements

A reverse proxy compatible with `POST /v1/chat/completions` (with and without SSE) that selects, per request, one of N `llama-server` instances, maximizing prefix cache reuse without creating hotspots.

Functional requirements:

- Configurable routing policy: `random`, `round-robin`, `least-inflight`, `cache-only`, `cache-and-load`
- Token-by-token streaming, with no response buffering
- Cancellation propagated to the backend when the client disconnects
- Health checking with automatic backend removal and reintegration
- Retry on another backend only if no bytes have been sent to the client
- `429` with `Retry-After` when all backends are saturated

Non-functional requirements: routing decision overhead under 2 ms at p99, bounded and configurable index memory, no prompt content in logs or in the index (hashes only).

Out of scope: KV cache transfer between nodes, disaggregated prefill/decode, autoscaling, authentication, multiple models, high availability of the router itself.

## Architecture

A single service using hexagonal architecture, with a separation between the data plane (request path) and the control plane (backend health and state).

```text
                         client
                            │  HTTP / SSE
┌───────────────────────────▼────────────────────────────┐
│ adapter in     ChatController                          │
├────────────────────────────────────────────────────────┤
│ application    RouteRequestUseCase                     │
├────────────────────────────────────────────────────────┤
│ domain         PromptFingerprinter                     │
│                PrefixIndex        (radix tree)         │
│                LoadTracker                             │
│                RoutingPolicy      (Strategy)           │
│                AdmissionController                     │
├────────────────────────────────────────────────────────┤
│ adapter out    LlamaServerClient   HealthProber        │
│                Micrometer / OTel                       │
└───────────────────────────┬────────────────────────────┘
                 ┌──────────┼──────────┐
                 ▼          ▼          ▼
              llama-1    llama-2    llama-3
```

The domain has no dependency on Spring, HTTP or llama.cpp.

Request lifecycle:

1. The controller validates the payload and generates a `requestId`.
2. The fingerprinter serializes the messages canonically, splits them into 256-byte blocks and computes chained hashes: `h[i] = xxh3(h[i-1] || block[i])`. Chaining ensures a block only matches if the entire preceding prefix matched.
3. `PrefixIndex` returns, per backend, the number of consecutive known blocks.
4. `LoadTracker` returns the in-flight work per backend.
5. `RoutingPolicy` computes the cost of each candidate and selects one. Capacity and load are reserved atomically; if the reservation fails, selection is recomputed.
6. The HTTP client forwards the request with `cache_prompt: true` and relays the stream.
7. On the first token, the prefix is recorded for that backend and TTFT is measured.
8. On completion, error or cancellation, the reservation is released in a `finally` block.

## Components

**PromptFingerprinter.** Canonical serialization preserves message order and includes roles, content and any field that alters the rendered prompt, such as tool definitions. Sampling parameters (`temperature`, `top_p`, `seed`) are excluded. Byte blocks approximate token prefixes and avoid a tokenization round trip on the hot path.

**PrefixIndex.** A radix tree over the hash sequence. Each node holds the set of backends likely to have that prefix and its last access time. Reads are lock-free and writes use fine-grained locking per subtree. Eviction is LRU plus TTL, with a per-backend block budget calibrated to the actual cache capacity of `llama-server`. When a backend goes down or restarts, its entries are invalidated in O(1) through an epoch counter and cleaned up lazily.

The index is approximate: it infers cache state from the router's own decisions. A false positive costs latency and never affects correctness.

**RoutingPolicy.** The primary policy, `cache-and-load`, is defined as:

```text
remainingPrefill(b) = promptBlocks - cachedBlocks(b)
cost(b)             = α * remainingPrefill(b)
                    + β * pendingPrefill(b)
                    + γ * activeDecodes(b)

target              = argmin cost(b), over healthy backends with a free slot
```

`α`, `β` and `γ` are configurable. Ties are broken with power of two choices to prevent concurrent requests from herding onto the same backend.

**LoadTracker.** Per-backend counters for estimated prefill work and requests in decode. Load is reserved at decision time and moves from prefill to decode on the first token. All transitions are idempotent, so a cancellation racing with a completion cannot release the same reservation twice.

**AdmissionController.** A per-backend semaphore sized to the number of slots (`--parallel`), a bounded global queue with deadlines, and early rejection when the estimated wait exceeds the deadline.

**HealthProber.** Polls `/health` at a fixed interval and combines the result with passive error detection from live requests. Each backend moves through four states:

1. `HEALTHY`: receives traffic normally. A failed probe or request moves it to `SUSPECT`.
2. `SUSPECT`: receives traffic only if no healthy backend has capacity. A success moves it back to `HEALTHY`, while N consecutive failures move it to `DOWN`.
3. `DOWN`: receives no traffic, and its index entries are invalidated. A successful probe moves it to `RECOVERING`.
4. `RECOVERING`: receives a limited amount of traffic. M successes move it to `HEALTHY`, and a failure moves it back to `DOWN`.

## Failure semantics

How a failure is handled depends on how far the request has progressed:

1. **Before reaching a backend.** If all backends are saturated, the router returns `429` with `Retry-After`. If all backends are down, it returns `503`.
2. **While connecting.** If the connection is refused, the backend is marked `SUSPECT` and the request is retried on the next best backend.
3. **After connecting, before the first byte.** On a `5xx`, the request is retried once on another backend. On a first-token timeout, the upstream request is aborted and retried if the deadline allows.
4. **Mid-stream.** If the backend dies, the router terminates the stream with an SSE error event. There is no retry, since part of the response has already reached the client.
5. **At any point.** If the client disconnects, the router aborts the upstream request and releases the reservation.

## Patterns

- Ports and Adapters to isolate the domain
- Strategy for routing policies
- State for the backend lifecycle
- Circuit Breaker per backend
- Bulkhead and Load Shedding in admission control
- End-to-end backpressure, so a slow client does not accumulate the response in memory
- Structured logging with `requestId` and trace context

## Technologies

- **Language:** Java 25, for mature virtual threads under long-lived I/O.
- **Framework:** Spring Boot 4 with Spring MVC, which allows readable blocking code on virtual threads.
- **HTTP client:** `java.net.http.HttpClient`, which supports streaming with no extra dependency.
- **Hashing:** xxHash (XXH3), which is fast. There is no cryptographic requirement.
- **Resilience:** Resilience4j, for an established circuit breaker implementation.
- **Backends:** three `llama-server` instances running Qwen2.5-0.5B-Instruct Q4 on CPU.
- **Observability:** Micrometer and OpenTelemetry for instrumentation, Prometheus for metrics, Tempo for traces, Grafana for visualization.
- **Testing:** JUnit 5 for unit tests, Testcontainers for integration, Toxiproxy for fault injection, jqwik for property-based tests, jcstress for concurrency.
- **Performance:** JMH for microbenchmarks, k6 for load generation, JFR for profiling.
- **Infrastructure:** Docker Compose for a reproducible environment, GitHub Actions for CI.

## Observability

Each request produces a trace with spans for fingerprinting, index lookup, admission, upstream prefill and upstream decode. Metrics are emitted along the same path.

At admission and decision time:

- `router.queue.depth`: gauge of requests waiting for admission.
- `router.requests.rejected`: counter of rejected requests, labeled by `reason`.
- `router.decision.duration`: histogram of the time spent choosing a backend, labeled by `policy`.

While the response is being produced:

- `router.ttft`: histogram of time to first token, labeled by `policy` and `backend`.
- `router.inter_token_latency`: histogram of the time between tokens, labeled by `policy` and `backend`.

When the request finishes:

- `router.request.duration`: histogram of total latency, labeled by `policy`, `backend` and `outcome`.
- `router.cache.reused_tokens`: counter of prompt tokens served from cache, labeled by `backend`. It is taken from the timing data reported by `llama-server`, so the cache hit rate is measured independently of the index's predictions.

Continuously, as internal state changes:

- `router.index.size`: gauge of index entries, labeled by `backend`.
- `router.index.evictions`: counter of evicted entries, labeled by `reason`.
- `router.backend.state`: gauge of each backend's health state, labeled by `backend` and `state`.

## Testing and benchmarking

- Unit tests across the domain
- Property-based tests comparing the radix tree against a naive implementation
- A dedicated test proving that index false positives do not affect response correctness
- jcstress tests for load reservation and concurrent index writes
- Integration tests against a fake backend with controllable latency
- Chaos tests with Toxiproxy: slow backend, connection cut mid-stream, backend restart

The benchmark runs five workloads against all five policies, with a fixed seed and at least 5 repetitions:

1. Multi-turn chat with growing history
2. Questions over 20 long documents with Zipf popularity
3. A single system prompt shared by all requests (hotspot case)
4. Fully random prompts (control, expected gain is zero)
5. A backend killed under load

Each `llama-server` runs on dedicated CPUs (`cpuset`), and the llama.cpp in-RAM prompt cache configuration is fixed and recorded with the results. Caches are reset between runs.

## Target metrics

Performance gains are measured against `round-robin` on workload 2 unless stated otherwise.

Latency and throughput:

- TTFT p50 reduced by 50% or more
- TTFT p95 reduced by 30% or more
- Throughput increased by 25% or more

Cache and balance:

- Cache hit rate (reused tokens / prompt tokens) of 70% or more
- Load ratio between the most and least used backend under 2x on workload 3
- TTFT p50 regression under 5% on workload 4

Router overhead:

- Routing decision under 2 ms at p99
- Total proxy overhead under 10 ms at p99, measured with the fake backend

Reliability and quality:

- Routing to a dead backend stops in under 3 s
- Domain test coverage of 85% or more

## References

**Reference implementations**

- [llm-d Router](https://github.com/llm-d/llm-d-router) (Go): the closest project to this one, with prefix cache and load scorers
- [SGLang Model Gateway](https://docs.sglang.io/docs/advanced_features/sgl_model_gateway) and [SGLang repository](https://github.com/sgl-project/sglang) (Rust router): cache-aware and power-of-two routing
- [NVIDIA Dynamo](https://github.com/ai-dynamo/dynamo) (Rust, Python): KV-aware router with a radix tree indexer
- [Gateway API Inference Extension](https://github.com/kubernetes-sigs/gateway-api-inference-extension): the Kubernetes API and protocol for inference-aware routing
- [AIBrix](https://github.com/vllm-project/aibrix): LLM serving infrastructure with a routing gateway
- [Mooncake](https://github.com/kvcache-ai/Mooncake): Moonshot AI's serving platform, including published request traces

**Architecture and design docs**

- [Dynamo: KV-aware routing](https://docs.nvidia.com/dynamo/knowledge-base/concepts/system-architecture/kv-aware-routing)
- [Dynamo: routing concepts](https://docs.nvidia.com/dynamo/components/router/routing-concepts)
- [GKE Inference Gateway](https://docs.cloud.google.com/kubernetes-engine/docs/concepts/about-gke-inference-gateway)
- [Intelligent inference scheduling with llm-d](https://developers.redhat.com/articles/2026/06/11/intelligent-inference-scheduling-llm-d-red-hat-ai)

**Papers**

- [Mooncake: A KVCache-centric Architecture for Serving LLM Chatbot](https://www.usenix.org/conference/fast25/presentation/qin) (FAST '25)
- [SGLang: Efficient Execution of Structured Language Model Programs](https://arxiv.org/abs/2312.07104) (RadixAttention)
- [Efficient Memory Management for LLM Serving with PagedAttention](https://arxiv.org/abs/2309.06180) (vLLM)

**Model and inference server**

- [llama.cpp server](https://github.com/ggml-org/llama.cpp/tree/master/tools/server): API, flags, slots and metrics
- [KV cache reuse with llama-server](https://github.com/ggml-org/llama.cpp/discussions/13606): practical tutorial on prefix reuse
- [Qwen2.5-0.5B-Instruct-GGUF](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF): quantized model that runs on CPU

**Libraries**

- [hash4j](https://github.com/dynatrace-oss/hash4j): pure Java XXH3 implementation
- [Spring Boot](https://docs.spring.io/spring-boot/)
- [Resilience4j](https://github.com/resilience4j/resilience4j)
- [Micrometer](https://docs.micrometer.io/)
- [OpenTelemetry Java](https://opentelemetry.io/docs/languages/java/)

**Testing and performance tooling**

- [Testcontainers for Java](https://java.testcontainers.org/)
- [Toxiproxy](https://github.com/Shopify/toxiproxy): network fault injection
- [jqwik](https://jqwik.net/): property-based testing
- [jcstress](https://github.com/openjdk/jcstress): concurrency testing
- [JMH](https://github.com/openjdk/jmh): microbenchmarks
- [k6](https://grafana.com/docs/k6/latest/): load testing

**Observability stack**

- [Prometheus](https://prometheus.io/docs/)
- [Grafana](https://grafana.com/docs/grafana/latest/)
- [Grafana Tempo](https://grafana.com/docs/tempo/latest/)
