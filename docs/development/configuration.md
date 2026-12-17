# Configuration

The application uses standard Spring Boot profiles and environment variable resolution. There is no custom configuration loader and no `.env` library.

## Profiles

No profile is set in `application.properties`. Always activate one explicitly with `SPRING_PROFILES_ACTIVE`.

- `local`: local development. Verbose logging and Actuator health details. Defined in `application-local.properties`, which must not contain secrets.
- `test`: automated tests. Random port, quiet logging, Docker Compose and DevTools disabled. Defined in `application-test.properties`. Tests select it with `@ActiveProfiles("test")`, so no environment setup is needed.
- `prod`: production. Defined in `application-prod.properties`, which references environment variables only and contains no secrets.

Shared defaults (application name, default HTTP port, Actuator defaults) live in `application.properties`.

## Environment variables

- `SPRING_PROFILES_ACTIVE`: active profile (`local`, `test` or `prod`). Set it for every run outside the test suite.
- `SERVER_PORT`: HTTP port. Optional locally, default `8080`. Required in `prod`: startup fails with an unresolved placeholder error if it is missing.
- `LOG_LEVEL`: root log level. `prod` only, optional, default `INFO`.
- `APP_LOG_LEVEL`: log level for `io.github.miqu3iasg.llm_kv_cache_load_balancer`. `prod` only, optional, default `INFO`.
- `MANAGEMENT_ENDPOINTS`: Actuator web endpoints exposed. `prod` only, optional, default `health,info,prometheus`.

`.env.example` is the template for local values.

## Secrets and integrations

- The project currently has no database, external API, authentication or storage integration, so no credentials or tokens are required.
- When an integration is added, add its variables to `.env.example` and reference them from Spring properties as `${VARIABLE_NAME}`.
- Never put real values in `application-prod.properties`, `.env.example` or any other committed file.
- Secrets belong in `.env` locally and in the deployment platform's environment in production.

## Local development

Spring Boot does not read `.env` by itself. Export it in the terminal before starting the application, once per terminal session.

Create the local file from the template:

```bash
cp .env.example .env
```

Set at least these values in `.env`:

```dotenv
SPRING_PROFILES_ACTIVE=local
SERVER_PORT=8080
```

Load the variables into the current Zsh session:

```bash
# Automatically export all variables defined from this point onward.
set -a

# Load the variables from .env into the current Zsh session.
source .env

# Disable automatic exporting of subsequently defined variables.
set +a
```

Run the application:

```bash
./mvnw spring-boot:run
```

## Tests

Tests use the `test` profile and do not read `.env`. They never connect to production resources.

```bash
./mvnw test
```

## Production

Supply variables through the deployment platform. Do not copy or source `.env` in production.

- Required: `SPRING_PROFILES_ACTIVE=prod` and `SERVER_PORT`.
- Optional: `LOG_LEVEL`, `APP_LOG_LEVEL`, `MANAGEMENT_ENDPOINTS`.

Platform environment, minimum:

```bash
SPRING_PROFILES_ACTIVE=prod
SERVER_PORT=8080
```

To simulate production locally, pass the variables inline:

```bash
SPRING_PROFILES_ACTIVE=prod \
SERVER_PORT=8080 \
./mvnw spring-boot:run
```

## Pending documentation

- Router settings defined in the technical specification (backend list, routing policy and its weights, index limits, health thresholds, queue and timeout values) are not covered here. Document each one, with its default, as it is implemented. See `TASKS.md`.
