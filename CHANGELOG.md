# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/), and this project adheres
to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [16.4.0] - 2026-12-31

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 44.6.1 → 44.7.0 (minor)

## [16.3.2] - 2026-12-31

### Changed
- Maven wrapper: use the script-only wrapper of maven-wrapper 3.4.0 without the `maven-wrapper.jar`

## [16.3.1] - 2026-12-30

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 44.6.0 → 44.6.1 (patch)

## [16.3.0] - 2026-12-30

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 44.5.0 → 44.6.0 (minor)

## [16.2.0] - 2026-12-30

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 44.2.0 → 44.5.0 (minor)

## [16.1.0] - 2026-12-23

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 44.1.0 → 44.2.0 (minor)

## [16.0.0] - 2026-12-22

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 43.4.0 → 44.1.0 (major)

## [15.1.0] - 2026-12-18

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 43.3.0 → 43.4.0 (minor)

## [15.0.0] - 2026-12-18

### Breaking changes
- `jeap-reaction-observer-web` no longer depends on `jeap-reaction-observer-kafka`, and neither does
  `jeap-reaction-observer-mcp`. `jeap-reaction-observer-service-instance` adds it; an instance that builds on the web
  module directly has to add it to keep the Kafka input.

### Added
- Ingestion API, an API of its own for reporting services: `PUT /ingestion-api/reaction-reports/{reportId}` accepts
  reaction reports of services without jEAP Messaging, with a UUID version 7 as report id and the role
  `<system-name>_@reactions_#report`, documented in the Springdoc group `reaction-observer-service-ingestion-api`
  (see [Reaction reports over HTTP](docs/reaction-reports.md)). A
  repetition is counted once, also while its first attempt is being stored; another report under the same id is
  answered `409`.
- Table `reaction_report` with the ids of the received reports, deleted by the housekeeping of the observed reactions.
- The error answers of the service carry the trace id of the request in the property `traceId`.
- An entry of a report whose component and reaction id together exceed 2400 bytes in UTF-8, the limit of their unique
  index, is skipped (`invalid_count`) instead of failing the report; a component of more than 1024 bytes is
  answered `400`. The same holds for text with the NUL character, which PostgreSQL cannot store, and for timestamps
  outside 1970 to 9999.
- Properties `jeap.reaction.observer.service.ingestion.max-report-size` (`8MB`), `max-concurrent-reports` (`8`) and
  `retry-after` (`5s`).
- Operation without Kafka: `jeap.reaction.observer.service.kafka.enabled=false` starts neither jEAP Messaging nor
  Kafka and needs no topics (see [Configuration](docs/configuration.md#inputs)).
- Metric `reaction_observer_service_skipped_report_entries_total{reason}`.

### Changed
- A concurrent first identification of a reaction no longer fails: exactly one reaction is created, and the other
  identifications update its reaction model version. Over Kafka, such events no longer end up in the error handling.
- The default `spring.datasource.hikari.maximum-pool-size` is 30 instead of 20; allow for it in `max_connections`.
- Internal: `ReactionRepository.saveAll`, `Reaction.normalizeSystem`, `ReactionObserverMetrics.reportEntriesSkipped`,
  `ReactionReportRepository`, and new constructor arguments of `ReactionRepositoryImpl` and `ScheduledTasksService`.

## [14.2.0] - 2026-12-18

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 43.1.0 → 43.3.0 (minor)

## [14.1.0] - 2026-12-16

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 43.0.0 → 43.1.0 (minor)

## [14.0.0] - 2026-12-16

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 42.7.0 → 43.0.0 (major)

## [13.9.0] - 2026-12-13

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 42.6.0 → 42.7.0 (minor)

## [13.8.0] - 2026-12-09

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 42.5.0 → 42.6.0 (minor)

## [13.7.0] - 2026-12-09

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 42.2.0 → 42.5.0 (minor)

## [13.6.0] - 2026-12-08

### Added
- MCP: `system` and `component`, and `reaction` in the count tools, take up to 50 comma-separated values, so that an
  agent gets several components or reactions in one call.

### Changed
- MCP: interfaces carry the `topic` of a message, so that the same message on several Kafka topics is told apart;
  `find_interfaces` also matches and orders by the topic.
- MCP: systems are grouped (`groupBy=SYSTEM`) and sorted ignoring case, as the `system` filter already matched them.
- MCP: `get_observer_status` fails with `SYSTEM_NOT_FOUND` or `COMPONENT_NOT_FOUND` for an unknown name instead of
  returning an empty list.
- MCP: `interfaceType` without `interfaceRef` is rejected with `INVALID_PARAMETER` instead of being ignored, except in
  `find_interfaces`, where it is a filter of its own.
- MCP: text parameters may be up to 4096 characters long.
- MCP: the count tools no longer take a `stage`, like the graph tools; the server instructions name the stage of the
  server, and the error code `STAGE_NOT_SERVED` is gone.
- Internal types: `InterfaceRef` has a `topic`; `ReactionFilter` has `systems` and `components` lists.

### Upgrade notes
- MCP clients that pass `interfaceType` without `interfaceRef`, or an unknown name to `get_observer_status`, now get
  an error instead of an unfiltered or empty answer.
- `get_reaction_frequencies`, `get_recent_counts` and `find_changes` no longer take `stage`, and their `query` no
  longer echoes it; the stage stays in `source.stage`.

## [13.5.0] - 2026-12-08

### Changed
- Always use topic-specific message identity; remove activation-state queries and legacy-mode branches from
  `ReactionRepositoryImpl` (internal constructor no longer takes `JdbcTemplate`).
- Remove unreferenced legacy message interfaces. Keep the state table for running 13.4 instances.
- Requires 13.4 on every instance before rolling deployment; see
  [docs/architecture.md](docs/architecture.md#message-identity-across-kafka-topics).

## [13.4.0] - 2026-12-08

### Changed
- Activate topic-specific message identity: messages of the same type and variant on different Kafka topics are
  separate nodes, and API v2 sets their `topic`. Stored reactions are migrated in one transaction, during which
  identification and graph reads wait. Every message node gets a new id in API v1 and v2.
- Queue new identification and graph-read transactions behind activation so continuous traffic cannot starve the migration.
- Requires 13.3 on every instance before a rolling deployment; see
  [docs/architecture.md](docs/architecture.md#message-identity-across-kafka-topics).



## [13.3.0] - 2026-12-07

### Added
- Prepare topic-specific message identity for a two-step rolling deployment; it is activated by a later release.
  Do not change `topic_identity_state` by hand. Deploy 13.3 to all instances before the activating release.
- API v2: message nodes and interface index entries have a `topic` field, `null` until activation.

### Changed
- API v1: the graph of a message type combines all nodes with the same type and variant.
- The FQN of an interface no longer has a length limit.
- Internal types: `Message`, `RegisteredInterface` and `InterfaceGraphIndexEntryDto` have a `topic`;
  `ReactionRepositoryImpl` needs a `JdbcTemplate`.



## [13.2.0] - 2026-12-06

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 42.0.0 → 42.2.0 (minor)

## [13.1.0] - 2026-12-04

### Added
- New optional module `jeap-reaction-observer-mcp`: an MCP server that lets AI agents read the reaction graph of the
  stage (`get_reaction_graph`, `find_interfaces`, `find_causes`, `find_reactions`, `get_observer_status`) and how
  often reactions occurred (`get_reaction_frequencies`, `get_recent_counts`, `find_changes`). An instance adds the
  module and sets `jeap.reaction.observer.mcp.stage` and `jeap.mcp.security.resource-uri`. See
  [MCP server](docs/mcp.md).

### Changed
- The default connection pool size (`spring.datasource.hikari.maximum-pool-size`) is 20 instead of 10, so that the
  MCP tools can hold up to 8 connections without starving the Kafka listeners, the REST API and the scheduled jobs.
  An instance that sets its own pool size is not affected.
- New indexes on the daily counts by reaction and day, for the count queries.
- Some internal Java types changed: `GraphHolder` implements the new domain interface `ReactionGraphSource`.

## [13.0.0] - 2026-12-03

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.46.0 → 42.0.0 (major)

## [12.30.0] - 2026-12-02

### Added
- The API v2 shows which reaction replaced which when a component moves to a later reaction model version: a
  `PREDECESSOR` edge leads from the reaction reported now to the one reported before, and the earlier one gets the
  `status` `SUPERSEDED` once the new one was observed on a later day. There is nothing to configure. See
  [Predecessors and status](docs/rest-api.md#predecessors-and-status) for the meaning and the limits.
- New field `lastObserved` on a reaction node of the API v2.

### Changed
- `reactionModelVersion` of a reaction node of the API v2 is the reaction model version of its last observed day
  instead of always `1`. The entity tags of the API v2 usually move once a day now. The API v1 is unchanged.
- An event that reports a reaction model version below 1 is rejected with the permanent error
  `INVALID_REACTION_MODEL_VERSION` instead of stored. The library does not report such a version.
- `reaction_observer_service_unparsable_interfaces_total` counts an interface once it is in the graph (see
  [Metrics](docs/metrics.md)).
- Some internal Java types changed incompatibly. A service instance needs no change: the types of the modules are no API
  for other projects (see [Modules](docs/architecture.md#modules)), which is why this still is a minor version.
  Replaced: `ObservedReactionsAggregatedRepository.getMedianPerReaction` by `getStatisticsPerReaction`,
  `ReactionGraphRepository` by `ReactionRepository.findAllRegistered`, and the constructors of
  `ReactionGraphBuilderService` and of the graph node `Reaction`. `ReactionObserverMetrics` is an interface, with
  its implementation in the new module `jeap-reaction-observer-micrometer`: a test context that starts the domain
  or the persistence without the web module has to provide one, e.g. a mock.

### Fixed
- The graph of a system matches the name of the system as the index of the systems does, also for names that
  differ only in a character such as `i` and the dotless `ı`.

### Upgrade notes
- A migration adds the column `observed_reactions_aggregated.reaction_model_version`.
- Deploy this version before the components of an environment move to reaction model version 2, and not while the
  daily aggregation runs (01:00 by default). Otherwise edges are missing until the affected days have left the
  statistics window. See "Existing data" and "Operating the service" in
  [Lineage and status](docs/architecture.md#lineage-and-status).

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.45.1 → 41.46.0 (minor)

## [12.29.0] - 2026-12-02

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.44.0 → 41.45.1 (minor)

## [12.28.0] - 2026-11-26

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.42.0 → 41.44.0 (minor)

## [12.27.0] - 2026-11-25

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.41.0 → 41.42.0 (minor)

## [12.26.0] - 2026-11-23

- Reactions triggered by an HTTP request are stored whatever the length of the name of the operation: the column
  `reaction.reaction_id` is extended from 1024 to 2048 characters. The id of such a reaction starts with the id of
  its trigger, which embeds the encoded name of the operation, and is up to 1582 characters long.

## [12.25.0] - 2026-11-22

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.39.0 → 41.41.0 (minor)

## [12.24.0] - 2026-11-18

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.37.0 → 41.39.0 (minor)

## [12.23.0] - 2026-11-16

- New API v2 under `/api/v2/graphs` with every kind of interface (messages, HTTP operations, types the service does
  not know), a graph and an index entry per interface, and entity tags of its own. An HTTP operation the caller
  named has a `provider` starting with `//`. See [docs/rest-api.md](docs/rest-api.md#api-v2) for the model and the
  contract for consumers.
- The API v1 is unchanged. The OpenAPI document is split into the groups `reaction-observer-service-api` (v1 and
  the endpoints without a version, `1.0.0`) and `reaction-observer-service-api-v2` (`2.0.0`).

## [12.22.0] - 2026-11-15

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.36.0 → 41.37.0 (minor)

## [12.21.0] - 2026-11-11

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.34.0 → 41.36.0 (minor)

## [12.20.0] - 2026-11-10

- Consumes `reaction-identified-event` 2.1.0 and `reactions-observed-event` 1.1.0 and stores the reaction model version
  of the last identification per reaction, and the reaction model version and unidentified actions per count. Events
  without these values count as reaction model version 1 without unidentified actions.
- The test builders can set the reaction model version and the unidentified actions.

## [12.19.1] - 2026-11-10

- Reactions with HTTP requests (`http_request`) or observation types the service does not know are stored, and the
  graph is built with a node per kind of interface (message, HTTP operation, generic interface) instead of failing.
  An FQN of a known type that cannot be parsed becomes a generic interface and is counted in
  `reaction_observer_service_unparsable_interfaces_total`.
- The type and FQN of an interface can now be up to 1024 characters long, observation ids up to 4096.
- Counts of unknown reaction ids are skipped and counted in `reaction_observer_service_unknown_reaction_counts_total`
  instead of failing the whole `reactions-observed-event`; the other counts of the event are saved. Counts that
  arrive before the identification of their reaction are therefore lost.
- The graph endpoints of the API v1 keep their format and show messages only: other interfaces are removed, reactions without a message
  are removed, and reactions triggered by something else are shown without a trigger.
- The test builders can create HTTP request observations (`TestObservation.ofHttpRequest`) and observations of any
  type (`TestObservation.ofType`).

## [12.19.0] - 2026-11-10

- Do not use this version: it was released with a syntax error in a flyway migration that prevented the service from starting on some databases.

## [12.18.0] - 2026-11-09

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.29.1 → 41.34.0 (minor)

## [12.17.2] - 2026-11-03

- Raised the default of `jeap.reaction.observer.service.housekeeping-observed-reactions-max-deletions-per-run` from
  `500000` to `10000000`, as the lower default can be below the number of observed reactions ingested per day, in
  which case a backlog never shrinks.

## [12.17.1] - 2026-11-01

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.29.0 → 41.29.1 (patch)

## [12.17.0] - 2026-10-28

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.27.0 → 41.29.0 (minor)

## [12.16.1] - 2026-10-27

- Fixed the housekeeping of observed reactions, which could not complete on large tables: it now deletes by the
  indexed observation date and in batches that each commit on their own. The batch size is configurable with
  `jeap.reaction.observer.service.housekeeping-observed-reactions-batch-size` (default `1000`), the maximum number
  of rows deleted per run with `jeap.reaction.observer.service.housekeeping-observed-reactions-max-deletions-per-run`
  (default `500000`).

## [12.16.0] - 2026-10-27

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.25.0 → 41.27.0 (minor)

## [12.15.0] - 2026-10-27

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.23.0 → 41.25.0 (minor)

## [12.14.0] - 2026-10-27

- Removed HTTP Basic authentication; the REST API now accepts OAuth2 bearer tokens with semantic roles only.

## [12.13.0] - 2026-10-21

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.21.0 → 41.23.0 (minor)

## [12.12.0] - 2026-10-18

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.19.0 → 41.21.0 (minor)

## [12.11.0] - 2026-10-12

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.18.1 → 41.19.0 (minor)

## [12.10.0] - 2026-10-11

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.17.1 → 41.18.1 (minor)

## [12.9.0] - 2026-10-07

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.14.0 → 41.17.1 (minor)

## [12.8.0] - 2026-10-02

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.13.0 → 41.14.0 (minor)

## [12.7.0] - 2026-10-01

### Fixed
- Work around the malformed `java-json-canonicalization:1.1` POM in license compliance checks; its Apache-2.0 license is verified separately.

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.10.0 → 41.13.0 (minor)

## [12.6.0] - 2026-09-27

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.9.0 → 41.10.0 (minor)

## [12.5.0] - 2026-09-23

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.7.0 → 41.9.0 (minor)

## [12.4.0] - 2026-09-17

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.5.1 → 41.7.0 (minor)

## [12.3.0] - 2026-09-16

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.3.0 → 41.5.1 (minor)

## [12.2.0] - 2026-09-15

### Added
- Reaction nodes carry their `median`, the median of their daily observation counts within the statistics
  window. It is counted per reaction and was serialized onto trigger edges only, so a reaction that no message
  triggered - one set off by a timer, or one whose trigger observation arrived incomplete - reached consumers
  with no number although it had been counted. Trigger edges keep their `median` unchanged.

### Changed
- `ReactionGraphRepository.buildFullGraph` takes the medians per reaction id and builds them into the graph.
  `ReactionGraphBuilderService` no longer enriches a finished graph: nodes and edges hold the same `Reaction`
  records, so enriching one of the two would leave records that no longer compare equal, and `GraphExtractor`
  matches an edge to its node by value. A downstream implementation of that interface has to take the map.
- The fingerprint of every graph changes once, because it covers the new field: on the first refresh after the
  upgrade, consumers see every entity tag move and re-fetch once, even where the graph itself did not change.

## [12.1.0] - 2026-09-15

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 41.1.0 → 41.3.0 (minor)

## [12.0.0] - 2026-09-13

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.11.0 → 41.1.0 (major)

## [11.1.1] - 2026-09-10

### Fixed
- Documentation: the link to the jEAP OAuth mock server in [Getting started](docs/getting-started.md) pointed at
  the libraries section instead of the reusable microservices section, which broke the documentation site build.

## [11.1.0] - 2026-09-09

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.9.2 → 40.11.0 (minor)

## [11.0.0] - 2026-09-09

### Breaking changes
- **Every instance must configure an authorization server and a system name**, or it does not start:
  `jeap.security.oauth2.resourceserver.authorization-server.issuer` (with a `jwk-set-uri`, or an issuer the
  starter can discover one from) and `jeap.security.oauth2.resourceserver.system-name`. There is no fallback
  to HTTP Basic alone: an instance serving only passwords looks healthy while being unusable to a consumer
  that authenticates with a token, and that failure would surface as a `401` in somebody else's import rather
  than here.
- A bearer token is authorized **only** by the semantic role `<system-name>_@reactions_#read` (and
  `..._#write`). The simple roles `reaction-observer-read` / `reaction-observer-write` are no longer accepted
  from a token; they remain what the two HTTP Basic users hold. One credential, one role model.
- HTTP Basic itself is unchanged - what is now required is that OAuth2 works **as well**.
- The graph resources answer from `GraphHolder.getSnapshot()` rather than from `getGraph()`. A downstream test
  that replaces the `GraphHolder` bean with a mock has to stub `getSnapshot()` - or, simpler, use the real bean
  and hand it a graph with `setGraph(graph)`; see [Testing](docs/testing.md).
- `application-localtest.yml` now points at a local jEAP OAuth mock server, so the documented local run keeps
  starting; the mock is only needed to obtain a token.


### Added
- Indexes of the reaction graphs: `GET /api/graphs/systems`, `/api/graphs/components` and `/api/graphs/messages`
  list every graph that exists with the entity tag of its content, so a consumer learns in one call what it has
  to fetch. The component index also names the system each component's reactions were published under. The
  `path` of an entry carries the servlet context path, so it can be fetched as it stands.
- Entity tags and conditional requests on every graph resource and index: `ETag` on the answer,
  `If-None-Match` honoured with `304 Not Modified`. The tag of an index entry is the same string the graph
  resource answers with.
- OAuth2 authentication beside HTTP Basic, on the API's own filter chain - so no CSRF token is needed with
  either mechanism.

### Changed
- The scheduled graph refresh no longer holds a ShedLock: the graph is held per JVM and rebuilding it writes
  nothing, so a lock left every instance but one serving the graph it built at startup. Every instance now
  refreshes its own, as the startup refresh always did.
- A refresh builds a snapshot of the graph with the fingerprint of every subgraph and the three index payloads
  serialized and tagged, so an index and a `304` no longer extract, serialize or hash anything per request.
  The snapshot is measured as `reaction_observer_service_graph_snapshot`.

## [10.3.0] - 2026-09-06

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.8.0 → 40.9.2 (minor)

## [10.2.0] - 2026-09-03

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.7.0 → 40.8.0 (minor)

## [10.1.0] - 2026-09-02

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.6.0 → 40.7.0 (minor)

## [10.0.0] - 2026-09-02

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.5.0 → 40.6.0 (minor)

## [9.4.0] - 2026-08-28

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.4.0 → 40.5.0 (minor)

## [9.3.0] - 2026-08-28

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.2.0 → 40.4.0 (minor)

## [9.2.0] - 2026-08-26

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.1.0 → 40.2.0 (minor)

## [9.1.0] - 2026-08-24

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 40.0.0 → 40.1.0 (minor)

## [9.0.0] - 2026-08-21

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 39.5.0 → 40.0.0 (major)

## [8.1.0] - 2026-08-19

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 39.0.1 → 39.5.0 (minor)

## [8.0.0] - 2026-08-16

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.6.0 → 39.0.1 (major)

## [7.4.0] - 2026-08-13

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.3.0 → 38.6.0 (minor)

## [7.3.0] - 2026-08-11

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.2.0 → 38.3.0 (minor)

## [7.2.0] - 2026-08-10

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.1.0 → 38.2.0 (minor)

## [7.1.0] - 2026-08-05

### Dependencies
- Updated dependencies

## [7.0.1] - 2026-08-02

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 38.0.0 → 38.0.1 (patch)

## [7.0.0] - 2026-07-29

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 37.6.0 → 38.0.0 (major)

## [6.3.0] - 2026-07-26

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 37.4.0 → 37.6.0 (minor)

## [6.2.0] - 2026-07-23

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 37.2.0 → 37.4.0 (minor)

## [6.1.0] - 2026-07-22

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 37.0.0 → 37.2.0 (minor)

## [6.0.0] - 2026-07-21

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.10.0 → 37.0.0 (major)

## [5.5.0] - 2026-07-18

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.9.0 → 36.10.0 (minor)

## [5.4.0] - 2026-07-15

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.7.0 → 36.9.0 (minor)

## [5.3.0] - 2026-07-13

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.3.1 → 36.7.0 (minor)

## [5.2.0] - 2026-07-08

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.2.0 → 36.3.1 (minor)

## [5.1.0] - 2026-07-06

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 36.1.0 → 36.2.0 (minor)

## [5.0.0] - 2026-06-30

### Dependencies
- **ch.admin.bit.jeap:jeap-spring-boot-parent**: 35.11.0 → 36.1.0 (major)

## [4.4.0] - 2026-06-23

### Changed

- Update parent from 35.6.0 to 35.11.0

## [4.3.0] - 2026-06-12

### Changed

- Update parent from 35.3.0 to 35.6.0

## [4.2.0] - 2026-06-08

### Changed

- The reaction graph now only presents reactions that have been observed within the statistics period.
  Reactions that have not been observed recently are no longer shown in the graph, while reactions themselves are
  never deleted and reappear in the graph as soon as they are observed again.

## [4.1.0] - 2026-06-04

### Changed

- Update parent from 35.0.0 to 35.3.0

## [4.0.0] - 2026-05-28

### Changed

- Official release with spring boot 4

## [2.27.0] - 2026-04-16

### Changed

- Update parent from 33.2.0 to 33.3.0

## [2.26.0] - 2026-04-13

### Changed

- Update parent from 33.1.1 to 33.2.0

## [2.25.0] - 2026-04-09

### Changed

- Update parent from 33.1.0 to 33.1.1

## [2.24.0] - 2026-04-09

### Changed

- Update parent from 33.0.0 to 33.1.0

## [2.23.0] - 2026-04-02

### Changed

- Update parent from 32.0.0 to 33.0.0

## [2.22.1] - 2026-04-02

### Changed

- Update postgres images to version 17.

## [2.22.0] - 2026-03-31

### Changed

- Update parent from 31.5.0 to 32.0.0

## [2.21.0] - 2026-03-26

### Changed

- Update parent from 31.4.0 to 31.5.0

## [2.20.0] - 2026-03-23

### Changed

- Update parent from 31.0.0 to 31.4.0

## [2.19.1] - 2026-03-16

### Changed

- Inserts a new interface row using the next sequence value an do  nothing on conflict to avoid potential issues with concurrent inserts of reactions with multiple actions.

## [2.19.0] - 2026-03-12

### Changed

- Update parent from 30.20.0 to 31.0.0

## [2.18.0] - 2026-03-09

### Changed

- Add new StatisticsController to retrieve the last observation date
- Update parent from 30.19.0 to 30.20.0

## [2.17.0] - 2026-03-05

### Changed

- Update parent from 30.18.0 to 30.19.0

## [2.16.0] - 2026-03-02

### Changed

- Update parent from 30.15.0 to 30.18.0

## [2.15.0] - 2026-01-28

### Changed

- Update parent from 30.14.0 to 30.15.0

## [2.14.0] - 2026-01-26

### Changed

- Update parent from 30.8.0 to 30.14.0

## [2.13.0] - 2026-01-14

### Changed

- Update parent from 30.7.0 to 30.8.0

## [2.12.0] - 2026-01-07

### Changed

- Update parent from 30.6.0 to 30.7.0

## [2.11.0] - 2025-12-23

### Changed

- Add endpoint to list known component names

## [2.10.0] - 2025-12-23

### Changed

- Update parent from 30.5.0 to 30.6.0

## [2.9.0] - 2025-12-19

### Changed

- Update parent from 30.4.0 to 30.5.0

## [2.8.0] - 2025-12-17

### Changed

- Update parent from 30.3.0 to 30.4.0

## [2.7.0] - 2025-12-16

### Changed

- Update parent from 30.2.0 to 30.3.0

## [2.6.0] - 2025-12-08

### Changed

- Update parent from 30.1.0 to 30.2.0

## [2.5.0] - 2025-12-05

### Changed

- Update parent from 30.0.0 to 30.1.0

## [2.4.0] - 2025-12-03

### Changed

- Update parent from 29.4.0 to 30.0.0

## [2.3.0] - 2025-12-02

### Changed

- Update parent from 29.2.0 to 29.4.0

## [2.2.0] - 2025-11-28

### Changed

- Update parent from 28.3.0 to 29.2.0

## [2.1.0] - 2025-11-14

### Changed

- Update parent from 27.4.0 to 28.3.0

## [2.0.0] - 2025-11-05

### Removed

- Removed observed reactions statistics api.

## [1.27.2] - 2025-10-17

### Changed

- System names are now saved in lower case for reactions.

## [1.27.1] - 2025-10-16

### Changed

- System name now case insensitiv when searching for system related reaction graph.


## [1.27.0] - 2025-10-08

### Changed

- The message graph shows also messages before and after the reactions related to the given message type and variant.

## [1.26.1] - 2025-10-03

### Changed

- SystemController does not return a null value in the systems list anymore.

## [1.26.0] - 2025-10-03

### Changed

- Update parent from 27.3.0 to 27.4.0

## [1.25.1] - 2025-10-01

### Fixed

- Fixed null system reaction graph handling.

## [1.25.0] - 2025-09-29

### Changed

- Update parent from 27.2.0 to 27.3.0

## [1.24.0] - 2025-09-19

### Changed

- Update parent from 27.1.1 to 27.2.0

## [1.23.0] - 2025-09-18

### Added

- Added new endpoint /api/graphs/components/{component-name} to retrieve component related reaction graph
- Added new endpoint /api/graphs/messages/{message-type} to retrieve message related reaction graph

## [1.22.0] - 2025-09-17

### Added

- Added new endpoint /api/graphs/systems/{system-name} to retrieve system related reaction graph

## [1.21.0] - 2025-09-16

### Added

- Added new endpoint /api/graphs to retrieve all reactions graph

## [1.20.0] - 2025-09-16

### Added

- Added new endpoint /api/systems/names to retrieve all system names

## [1.19.0] - 2025-09-16

### Added

- Implemented ReactionGraphBuilderService to generate and hold full, in memory domain graph.

## [1.18.0] - 2025-09-12

### Changed

- Adapt database schema to introduce interface table for reactions and actions.

## [1.17.0] - 2025-09-11

### Changed

- Update parent from 27.1.0 to 27.1.1

## [1.16.0] - 2025-09-10

### Changed

- Update parent from 26.76.0 to 27.1.0

## [1.15.0] - 2025-09-02

### Added

- Implemented graph-related classes for the graph rest api

### Changed

- Refactor domain structure by moving classes to 'models' package.

## [1.14.0] - 2025-09-02

### Changed

- Update parent from 26.75.0 to 26.76.0

## [1.13.0] - 2025-09-02

### Changed

- Cleanup unused columns, indices and endpoints after removing compatibility for old ReactionIdentifiedEvents

## [1.12.0] - 2025-09-01

### Added

- Removed backwards compatibility for old ReactionIdentifiedEvents

## [1.11.0] - 2025-08-27

### Added

- Save system name to reactions. 

## [1.10.0] - 2025-08-26

### Changed

- Update parent from 26.72.0 to 26.74.0

## [1.9.3] - 2025-08-26

### Changed

- Using native query instead of a JPA one to avoid out of memory errors when deleting observed reactions as part of the housekeeping process

## [1.9.2] - 2025-08-26

### Changed

- Fix missing acknowledgement of reaction observed events

## [1.9.1] - 2025-08-26

### Changed

- Added a new index for column idempotence_id in observed_reaction table

## [1.9.0] - 2025-08-05

### Changed

- Update parent from 26.71.0 to 26.72.0

## [1.8.0] - 2025-07-25

### Changed

- Update parent from 26.68.0 to 26.71.0

## [1.7.0] - 2025-07-08

### Changed

- Update parent from 26.67.0 to 26.68.0

## [1.6.0] - 2025-07-04

### Changed

- Update parent from 26.63.1 to 26.67.0

## [1.5.0] - 2025-06-20

### Changed

- Added support for reactions with multiple actions
- Update parent from 26.63.0 to 26.63.1
 
## [1.4.0] - 2025-06-19

### Changed

- Update parent from 26.61.0 to 26.63.0

## [1.3.0] - 2025-06-17

### Changed

- Update parent from 26.56.0 to 26.61.0

## [1.2.0] - 2025-06-12

### Changed

- Update parent from 26.55.0 to 26.56.0

## [1.1.0] - 2025-06-06

### Changed

- Update parent from 26.48.0 to 26.55.0

## [1.0.0] - 28.05.2025

### Changed

- Initial version
