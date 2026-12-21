# AGENTS.md

Guidance for coding agents working on this repository. To *use* the service, read [README.md](README.md) and
[docs/](docs/) instead.

jEAP Reaction Observer Service is a service template. Downstream projects build an instance on
`jeap-reaction-observer-service-instance`. The service takes in the reactions that services record with the
`jeap-reaction-observer` library, as Kafka events (optional) or as reaction reports over HTTP. It persists them,
aggregates the counts and serves the reaction graph through a REST API and an optional MCP server. This repository
covers the consumer side only. The producer side is documented in the `jeap-reaction-observer` library.
[docs/architecture.md](docs/architecture.md) has the modules, the write and read paths, the persistence model and the
lineage.

## Build and test

```bash
./mvnw verify    # full build with all tests; needs Docker (Testcontainers PostgreSQL)
```

The Kafka listener tests use an embedded broker. The persistence tests and the ITs in `jeap-reaction-observer-web`
and `jeap-reaction-observer-mcp` start PostgreSQL in Testcontainers. [docs/testing.md](docs/testing.md) describes the
shared test support and the local runtime (`docker/docker-compose.yml`, profile `localtest`).

## Module boundaries

- **Kafka is optional.** `jeap-reaction-observer-web` and `jeap-reaction-observer-mcp` must not depend on Kafka or
  jEAP Messaging at compile or runtime scope, because the service has to run without them. A Maven Enforcer rule in
  both poms checks it. They use `jeap-reaction-observer-kafka` with test scope only, and
  `jeap-reaction-observer-service-instance` brings it in.
- **Internal Java types.** The types of the domain, Kafka, Micrometer, persistence, web and MCP modules are
  internal. An incompatible change to them needs no major version, but the CHANGELOG entry names it. What
  instances and consumers build on is listed in [docs/architecture.md](docs/architecture.md#modules).

## APIs

- The service has two APIs, one per kind of consumer: the read API under `/api` and the ingestion API under
  `/ingestion-api`. Each has its own security filter chain and OpenAPI group. Keep them apart.
- Security is OAuth2 bearer tokens only, with the semantic roles `<system-name>_@reactions_#read`, `..._#write`
  and `..._#report` ([docs/rest-api.md](docs/rest-api.md)). Basic Auth is not supported.
- The OpenAPI of the ingestion API is code-first (group `reaction-observer-service-ingestion-api`).
  `ReactionReportContractIT` checks the example reports in
  `jeap-reaction-observer-web/src/test/resources/reaction-reports/examples/` against it. Reporters copy these
  examples to check what they send, so a changed example is a contract change.

## Domain rules

- `ReactionsObservedEventListener` stores counts keyed by the event's idempotence id.
- The graph is rebuilt from the persisted reactions and filtered to the statistics window.
- Predecessor edges and the status of a reaction are derived with every refresh (`Lineage`) and never stored.
- A new reaction model version needs an entry in `ObservationTypeCatalog`, after checking that it is additive
  ([docs/architecture.md](docs/architecture.md#lineage-and-status)).

## Database

Flyway migrations only. Add new `V*__*.sql` files under
`jeap-reaction-observer-persistence/src/main/resources/db/migration/common` and never edit an applied migration.

## Documentation

When public behavior changes, update the matching page under [docs/](docs/) (one topic per file) and the
documentation index in the README.
