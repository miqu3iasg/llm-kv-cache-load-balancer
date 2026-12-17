# Local setup

This guide prepares a fresh clone for local development and runs the application with the `local` profile.

The project is an early Spring Boot scaffold. It starts an embedded Tomcat server and exposes Actuator endpoints. The KV cache-aware router described in the [architecture overview](../architecture/overview.md) and the [technical specification](../architecture/techinical-specification.md) is not implemented yet.

Related documents: [Configuration](configuration.md) for profiles and variables, [Testing](testing.md) for the test suite.

## Prerequisites

Required:

- Git.
- JDK 25 or newer. `pom.xml` sets `java.version` to 25.
- Network access on the first build. The Maven wrapper downloads Maven (version in `.mvn/wrapper/maven-wrapper.properties`) and the dependencies from Maven Central.

Use `./mvnw` for every Maven command, so no global Maven is needed. On Windows, use `mvnw.cmd`.

Not required yet:

- Docker or Docker Compose. Compose support is disabled in every profile and `compose.yaml` defines no services, so `docker compose up` starts nothing.
- A database. There are no JDBC, JPA or migration dependencies.
- External services. No `llama-server` backend is configured, and the repository includes no Prometheus, Grafana or Tempo.

## Installation

Clone the repository, replacing `<repository-url>` with your team's URL:

```bash
git clone <repository-url>
cd llm-kv-cache-load-balancer
```

Verify the Java version. `./mvnw -version` prints the Java version Maven uses, and it must be 25 or newer:

```bash
java -version
./mvnw -version
```

If it reports an older version, point `JAVA_HOME` at a JDK 25+ installation:

```bash
export JAVA_HOME=/path/to/jdk-25-or-newer
export PATH="$JAVA_HOME/bin:$PATH"
```

Run the first build. It compiles the application, runs the tests and produces `target/llm-kv-cache-load-balancer-0.0.1-SNAPSHOT.jar`:

```bash
./mvnw clean package
```

## Environment

Spring Boot does not read `.env` by itself. Create the file from the template and export it in each new terminal session. The full variable reference is in [Configuration](configuration.md#environment-variables).

```bash
cp .env.example .env
```

For local development, `.env` needs at least:

```dotenv
SPRING_PROFILES_ACTIVE=local
SERVER_PORT=8080
```

- `SPRING_PROFILES_ACTIVE=local` is required to activate the local profile.
- `SERVER_PORT` is optional locally and defaults to `8080`.
- `LOG_LEVEL`, `APP_LOG_LEVEL` and `MANAGEMENT_ENDPOINTS` are production-only overrides.

Export the variables and confirm the profile is set:

```bash
set -a
source .env
set +a
echo "$SPRING_PROFILES_ACTIVE"
```

## Local profile file

`src/main/resources/application-local.properties` is optional and may not exist in a fresh clone. Without it, the `local` profile starts with the shared defaults. To enable verbose logging and the extra Actuator endpoints, create it with non-sensitive values:

```properties
logging.level.root=INFO
logging.level.io.github.miqu3iasg.llm_kv_cache_load_balancer=DEBUG
management.endpoints.web.exposure.include=health,info,metrics,prometheus
management.endpoint.health.show-details=always
spring.devtools.restart.enabled=true
```

Never put secrets in this file. Files under `src/main/resources` are copied into build artifacts. Secrets belong in `.env`.

## Running the application

With `.env` exported in the current terminal, start the application from the project root:

```bash
./mvnw spring-boot:run
```

The startup log should show the `local` profile as active and Tomcat listening on the configured port (`8080` by default).

Verify the application is healthy:

```bash
curl http://localhost:8080/actuator/health
```

A healthy application returns JSON containing `"status":"UP"`. Stop it with `Ctrl+C`.

- `/actuator/health` and `/actuator/info` are available by default.
- `/actuator/metrics` and `/actuator/prometheus` require the local profile file shown above.
- There are no business endpoints yet, so a request to `/` returns `404`.

To run the built jar instead, keep the variables exported:

```bash
java -jar target/llm-kv-cache-load-balancer-0.0.1-SNAPSHOT.jar
```

## Troubleshooting

- `release version 25 not supported` or `invalid target release: 25`: Maven is using a JDK older than 25. Set `JAVA_HOME` as shown in [Installation](#installation).
- Local profile not active, or `.env` changes ignored: the variables are exported per terminal session. Run the `set -a`, `source .env`, `set +a` commands again in the same terminal and restart the application.
- `Could not resolve placeholder 'SERVER_PORT'`: the `prod` profile is active and `SERVER_PORT` is missing. Use `SPRING_PROFILES_ACTIVE=local` locally, or see [Configuration](configuration.md#production).
- `Web server failed to start. Port 8080 was already in use`: set another value such as `SERVER_PORT=8081` in `.env`, reload it and start again.
- The wrapper cannot download Maven or dependencies: check network access to Maven Central and any proxy settings. On Unix, if the script is not executable, run `chmod +x mvnw`.
