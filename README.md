# KV Cache-Aware LLM Router

A reverse proxy for OpenAI-compatible chat completions that chooses which `llama-server` instance answers each request, to reuse prompt prefix cache without overloading any single backend.

The project is under active development. [TASKS.md](TASKS.md) tracks what is planned and what is done.

## The problem

Before a model writes its first word, it processes the whole prompt. The result is kept in the KV cache of the server that did the work. A regular load balancer ignores this, so a follow-up question about a long document can land on a server that has never seen it and repeat all the work.

## How it works

The router sits between applications and the model servers and exposes `POST /v1/chat/completions`, with and without streaming. For each request it combines two pieces of knowledge:

- Which prompt prefixes each backend has probably processed already.
- How busy each backend is right now.

It sends the request to the backend with the lowest estimated cost, so popular prompts spread to more backends as load grows. The router infers cache state from its own decisions, so a wrong guess costs latency and never correctness.

## Getting started

Requirements: Git and JDK 25 or newer.

```bash
./mvnw spring-boot:run
./mvnw test
```

Environment variables and profiles are required to run the application. See the [local setup guide](docs/development/setup.md) before the first run.

## Documentation

Design:

- [Overview](docs/architecture/overview.md)
- [Technical specification](docs/architecture/techinical-specification.md)

Development:

- [TASKS.md](TASKS.md)
- [Local setup](docs/development/setup.md)
- [Configuration](docs/development/configuration.md)
- [Testing](docs/development/testing.md)
- [Maven commands](docs/development/maven.md)
- [Commit guidelines](docs/development/commits.md)
