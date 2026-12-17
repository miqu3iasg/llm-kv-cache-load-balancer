# Testing

The current suite is a single Spring context smoke test: `LlmKvCacheLoadBalancerApplicationTests#contextLoads` loads the full application context with `@SpringBootTest` and imports `TestcontainersConfiguration`. A startup failure fails the test, so it has no explicit assertions.

There are no unit, property-based, concurrency, contract, end-to-end or performance tests yet. The planned test strategy is in `TASKS.md`.

Related documents: [Local setup](setup.md), [Configuration](configuration.md).

## Infrastructure

- Framework: JUnit Jupiter on Spring Boot. The Spring Boot version and the test dependencies (Actuator, validation and web MVC test starters, Spring Boot Testcontainers and Testcontainers JUnit Jupiter) are declared in `pom.xml`.
- Profile: Spring context tests use `@ActiveProfiles("test")`, which applies `src/test/resources/application-test.properties`. It disables Docker Compose and DevTools, uses a random port, lowers logging to `WARN` and exposes only the health endpoint.
- Environment: tests do not read `.env` and must not depend on developer-specific values or production resources.
- Docker: not required. `TestcontainersConfiguration` is an empty configuration class with no container beans. It is the place to define containers when a test needs one.
- Launcher: `TestLlmKvCacheLoadBalancerApplication` is a development-time launcher, not a test. It adds no tests to the Maven run.
- Data: there are no fixtures, datasets or database setup.

## Running tests

Use Java 25 or newer (see [Local setup](setup.md#prerequisites)). No `.env` export is needed.

Run the full suite:

```bash
./mvnw test
```

Run one test class:

```bash
./mvnw test -Dtest=LlmKvCacheLoadBalancerApplicationTests
```

Run one test method. Quote the value so the shell keeps the `#`:

```bash
./mvnw test -Dtest='LlmKvCacheLoadBalancerApplicationTests#contextLoads'
```

- All tests run together. There are no tags, test groups, Failsafe configuration or Maven profiles to separate unit from integration tests.
- `./mvnw package` runs the tests before packaging.
- Reports are written by Surefire to `target/surefire-reports/`.
- No coverage plugin is configured, so there is no coverage report yet.

## Writing tests

- Mirror the main package, `io.github.miqu3iasg.llm_kv_cache_load_balancer`, under `src/test/java`.
- Name test classes with the `Tests` suffix, use package-private visibility, and name methods after the behavior verified.
- Every test that starts a Spring context must declare `@ActiveProfiles("test")`. Plain unit tests need no Spring annotations and no profile.
- Test pure logic without Spring or containers, so it runs fast. Use `@SpringBootTest` only when wiring or configuration is what is being verified, and prefer narrower Spring test slices for web, validation or configuration behavior.
- Assert observable behavior explicitly. Each test verifies one behavior.
- Keep tests independent of execution order, sleeps, shared mutable state and external services.
- Isolate only real boundaries (external I/O, infrastructure) with fakes or Testcontainers. Do not mock components that are meant to work together.
- Keep test data inside the test or under `src/test/resources/`. Never commit real credentials or production values, and never use the `prod` profile.

The existing test is the pattern for context tests:

```java
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class LlmKvCacheLoadBalancerApplicationTests {

    @Test
    void contextLoads() {
    }
}
```

## Pending

- Dependencies and tooling named in the technical specification for jqwik, jcstress, Toxiproxy, JMH, k6 and a coverage tool are not set up yet. Document each one here, with its run command, when it is added.
- Container-backed tests, when introduced, define their containers in `TestcontainersConfiguration` and require a running Docker daemon.

## Troubleshooting

- `release version 25 not supported` or `invalid target release: 25`: Maven is using a JDK older than 25. See [Local setup](setup.md#installation).
- `No tests were found` or a pattern error: check the exact names, which are `LlmKvCacheLoadBalancerApplicationTests` and `contextLoads`, and quote method selectors as shown above.
- First run fails while downloading Maven or dependencies: check network access and proxy settings, as described in [Local setup](setup.md#troubleshooting).
- Docker or Testcontainers errors: the current suite does not need Docker. If a future test starts a container, make sure the Docker daemon is running and accessible to the user running Maven.
- Database errors: none are expected, since no database is configured.
- Unexpected behavior only when variables are exported: tests ignore `.env`, but variables exported in the shell, such as `SPRING_PROFILES_ACTIVE`, can still reach the process. Use a clean shell or unset them before investigating.
