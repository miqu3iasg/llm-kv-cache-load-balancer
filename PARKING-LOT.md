# Parking Lot

A collection of ideas, observations, and potential improvements identified during development.

This document serves as an informal holding area for ideas that are worth preserving but are not part of the current implementation scope. Entries are exploratory and do not represent commitments or planned work.

---

## Ideas

### Proposed folder structure

**Context**

Setting up the project folder structure, I created this skacth that I can use as a reference for a more solid structure for the project in the future.

**Proposed Direction**

A solid multi-module structure, using hexagonal architecture.

```text
llm-kv-cache-load-balancer/
├── pom.xml                          # parent POM
├── mvnw / .mvn/
├── README.md
├── TASKS.md
├── PARKING-LOT.md                   # ideas
├── .github/workflows/ci.yml
│
├── router-domain/                   # pure java
│   └── src/main/java/.../domain/
│       ├── fingerprint/             # PromptFingerprinter, CanonicalSerializer, BlockHasher
│       ├── index/                   # PrefixIndex (port), SimpleMapPrefixIndex, RadixPrefixIndex (M5)
│       ├── load/                    # LoadTracker, Reservation
│       ├── routing/                 # RoutingPolicy (Strategy), Random, RoundRobin,
│       │                            # LeastInflight, CacheOnly, CacheAndLoad, CostWeights
│       ├── admission/               # AdmissionController, slots, fila limitada
│       ├── health/                  # BackendState, BackendLifecycle (HEALTHY/SUSPECT/DOWN/RECOVERING)
│       └── model/                   # BackendId, RoutingRequest, Decision, RejectionReason
│
├── router-application/              # use cases and ports, depends only on domain
│   └── src/main/java/.../application/
│       ├── RouteRequestUseCase.java
│       └── port/
│           ├── BackendClient.java   # out port
│           ├── ClockPort.java       # injectable clock (TTL and testable timeouts)
│           └── MetricsPort.java
│
├── router-adapter-in/               # Spring MVC
│   └── src/main/java/.../adapter/in/web/
│       ├── ChatController.java      # POST /v1/chat/completions (SSE e não-SSE)
│       ├── RequestValidator.java
│       ├── ErrorMapper.java         # 400/413/429/503
│       └── RequestIdFilter.java
│
├── router-adapter-out/              # external integration
│   └── src/main/java/.../adapter/out/
│       ├── llama/                   # LlamaServerClient (java.net.http.HttpClient), SseParser
│       ├── health/                  # HealthProber
│       └── metrics/                 # Micrometer / OTel
│
├── router-app/                      # Bootstrap: Spring Boot, wiring, configuração
│   └── src/main/
│       ├── java/.../
│       │   ├── RouterApplication.java
│       │   └── config/              # @ConfigurationProperties (tipadas, fail-fast), beans
│       └── resources/
│           ├── application.yml
│           └── logback-spring.xml   # logs
│
├── router-testkit/                  # Fake backend plus fixtures (reused by multiples test modules)
│   └── src/main/java/.../fake/
│       └── FakeLlamaServer.java     # controllable latency, failures (M4), /health
│   └── src/main/resources/fixtures/ # real responses captured from llama-server
│
├── router-integration-tests/        # Testcontainers, Toxiproxy, contrato, e2e, chaos
│   └── src/test/java/.../
│       ├── integration/
│       ├── contract/                # same suite against fake and real llama-server
│       ├── chaos/
│       └── e2e/
│
├── router-jmh/                      # microbenchmarks (M5)
│   └── src/jmh/java/...
├── router-jcstress/                 # concurrency tests (M5)
│   └── src/jcstress/java/...
│
├── bench/                           # load and analysis (outside Maven)
│   ├── k6/
│   │   ├── workload-1-multiturn.py
│   │   ├── workload-2-zipf-docs.py
│   │   ├── workload-3-shared-prompt.py
│   │   ├── workload-4-random.py
│   │   ├── workload-5-kill-backend.py
│   │   └── lib/                     # seed, sampler Zipf, helpers
│   ├── data/                        # document generator
│   ├── scripts/                     # run-matrix, change of policy, cache reset
│   ├── analysis/                    # analysis and charting scripts
│   └── results/                     # raw data + seeds + hardware (gitignored or LFS)
│
├── deploy/
│   ├── docker-compose.yml           # 3x llama-server (cpuset) and router
│   ├── docker-compose.observability.yml   # Prometheus, Tempo, Grafana (M5)
│   ├── Dockerfile.router
│   ├── Dockerfile.fake-backend
│   ├── models/                      # mounted .gguf (gitignored)
│   ├── prometheus/prometheus.yml
│   ├── tempo/tempo.yml
│   └── grafana/{provisioning,dashboards}/
│
├── scripts/
│   └── smoke-cache-reuse.sh         # confirma reused tokens no llama-server
│
└── docs/
    ├── architecture/
    │   ├── overview.md
    │   ├── techinical-specification.md
    │   └── decisions/               # decision records (ADRs)
    ├── development/                 # setup, configuration, testing, maven, commits
    ├── routing-policies.md
    ├── backend-lifecycle.md
    ├── failure-semantics.md
    ├── api.md
    ├── limitations.md
    ├── observability.md
    └── benchmarks.md
```

**Notes**

my goal with this structure is to have a clear separation of responsibilities and a well-organized architecture that allows me to change servers easily. I could simplify this using a layered architecture, but that would couple the implementation to the llm server in a way that I don't want for this project.

**References**

- https://www.geeksforgeeks.org/java/hexagonal-architecture-in-java/
- https://alistair.cockburn.us/hexagonal-architecture
