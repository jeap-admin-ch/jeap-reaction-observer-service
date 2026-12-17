# Configuration reference

This page lists the properties verified in source code and default resources of jEAP Reaction Observer Service.
For local infrastructure examples see [Testing and local development](testing.md).

## Service properties

| Property | Required | Default / example | Verified from |
|---|---|---|---|
| `jeap.reaction.observer.service.kafka.enabled` | no | `true` | `KafkaInputAutoConfigurationFilter`, `ReactionObserverKafkaProperties` |
| `jeap.reaction.observer.service.kafka.reaction-identified-topic` | yes, with Kafka | `applicationplatform-reaction-identified` in packaged defaults; `reaction-identified` in tests/local example | `ReactionObserverKafkaProperties`, `reactionObserverDefaultProperties.properties`, `application-localtest.yml` |
| `jeap.reaction.observer.service.kafka.reactions-observed-topic` | yes, with Kafka | `applicationplatform-reactions-observed` in packaged defaults; `reactions-observed` in tests/local example | same as above |
| `jeap.reaction.observer.service.statistics-period-in-days` | yes | `30` | `ReactionObserverProperties`, default properties |
| `jeap.reaction.observer.service.data-aggregation-cron-expression` | yes | `0 0 1 * * *` | `ReactionObserverProperties`, default properties |
| `jeap.reaction.observer.service.housekeeping-observed-reactions-cron-expression` | yes | `0 0 3 * * *` | `ReactionObserverProperties`, default properties |
| `jeap.reaction.observer.service.housekeeping-observed-reactions-batch-size` | yes | `1000` | `ReactionObserverProperties`, default properties |
| `jeap.reaction.observer.service.housekeeping-observed-reactions-max-deletions-per-run` | yes | `10000000` | `ReactionObserverProperties`, default properties |
| `jeap.reaction.observer.service.housekeeping-aggregated-data-cron-expression` | yes | `0 0 5 * * *` | `ReactionObserverProperties`, default properties |
| `jeap.reaction.observer.service.graph-refresh-cron-expression` | yes | `0 0 6 * * *` | `ScheduledTasksService`, default properties |
| `jeap.reaction.observer.service.ingestion.max-report-size` | no | `8MB` | `IngestionProperties`, default properties |
| `jeap.reaction.observer.service.ingestion.max-concurrent-reports` | no | `8` | same as above |
| `jeap.reaction.observer.service.ingestion.retry-after` | no | `5s` | same as above |

## Inputs

The service takes reactions from two inputs: the events on Kafka and
[reports over HTTP](reaction-reports.md). The HTTP input is always on. The Kafka input is on unless
`jeap.reaction.observer.service.kafka.enabled` is `false`:

- **With Kafka** (the default): the module `jeap-reaction-observer-kafka` has to be on the classpath, as
  `jeap-reaction-observer-service-instance` puts it there. The topics and the configuration of jEAP Messaging
  (`jeap.messaging.kafka.*`) are required.
- **Without Kafka** (`false`): neither jEAP Messaging nor Kafka is started, even when the module is on the classpath.
  No broker, schema registry, topics or `jeap.messaging.kafka.*` configuration is needed, and settings that are left
  over are ignored. The health has no Kafka component. An instance may also leave the module out of its
  dependencies, and then needs no property at all.

The ingestion properties are described in [Reaction reports over HTTP](reaction-reports.md#limits-and-admission).

## API security

The API accepts **OAuth2 bearer tokens only**. Both properties below are required, and the service refuses
to start without them. They belong to the jEAP security starter:

| Property                                                            | Required | Default / example                      | Purpose                                                                                                   |
|---------------------------------------------------------------------|----------|----------------------------------------|-----------------------------------------------------------------------------------------------------------|
| `jeap.security.oauth2.resourceserver.authorization-server.issuer`   | **yes**  | `https://keycloak.example.ch/realms/x` | The token issuer - what makes the service a resource server. Give it a `jwk-set-uri` as well, or an issuer the starter can discover one from |
| `jeap.security.oauth2.resourceserver.system-name`                   | **yes**  | `myplatform`                           | Activates semantic authorization, and is the first part of the role name: `<system-name>_@reactions_#read` |

Both properties are checked at startup: the issuer lets the service validate tokens, and the system name
activates semantic-role authorization. The API grants read access to
`<system-name>_@reactions_#read`, aggregation access to `<system-name>_@reactions_#write` and the input of
reports to `<system-name>_@reactions_#report`. No HTTP Basic
users or password properties are required or supported.

The role carries **no tenant part**; see [REST API](rest-api.md) for why, and for the CSRF behaviour of the
API.

## MCP server

Only with the optional module `jeap-reaction-observer-mcp`; see [MCP server](mcp.md#setting-up-an-instance) for the
defaults it contributes.

| Property                                           | Required | Default / example                                 | Purpose                                                                     |
|----------------------------------------------------|----------|---------------------------------------------------|-----------------------------------------------------------------------------|
| `jeap.reaction.observer.mcp.stage`                 | **yes**  | `PROD`                                            | The stage the instance observes; the count tools only answer for this stage |
| `jeap.mcp.security.resource-uri`                   | **yes**  | `https://reaction-observer.example.ch/<path>/mcp` | The external URL of the MCP endpoint, including the servlet context path    |
| `jeap.reaction.observer.mcp.query-timeout-seconds` | no       | `8`                                               | Statement timeout of the database reads of a tool call                      |

## Spring Boot defaults shipped by the web module

The web module also ships these operational defaults in `reactionObserverDefaultProperties.properties`:

| Property | Default |
|---|---|
| `spring.application.name` | `jeap-reaction-observer` |
| `server.servlet.context-path` | `/${spring.application.name}` |
| `server.port` | `8080` |
| `spring.jpa.open-in-view` | `false` |
| `spring.jpa.hibernate.ddl-auto` | `validate` |
| `spring.datasource.type` | `com.zaxxer.hikari.HikariDataSource` |
| `spring.datasource.hikari.maximum-pool-size` | `30` |
| `spring.flyway.enabled` | `true` |
| `spring.flyway.locations` | `classpath:db/migration/common` |
| `jeap.swagger.status` | `OPEN` |

## Local profile example

`application-localtest.yml` shows one supported local setup, with Kafka:

- PostgreSQL on `jdbc:postgresql://localhost:5432/sample-db`
- Kafka bootstrap server `http://localhost:9092`
- Schema Registry `http://localhost:7781`
- topic names `reaction-identified` and `reactions-observed`

It also configures `jeap.messaging.kafka.system-name`, `monitor.prometheus.password`, and PostgreSQL driver details.
Those settings come from the surrounding jEAP platform libraries rather than from this repository's own configuration classes.
To run it without Kafka, see [Testing and local development](testing.md).

## Scheduling semantics

The schedules are implemented in `ScheduledTasksService` as follows:

- aggregation job: aggregates yesterday's raw observations
- observed-reaction housekeeping: deletes raw observations with an observation date before today, in batches of
  `housekeeping-observed-reactions-batch-size` rows that each commit on their own, so a run that is interrupted
  keeps the progress it made. A run stops after `housekeeping-observed-reactions-max-deletions-per-run` rows and
  leaves the rest to the next runs, so working off a large backlog does not keep the job running for hours. Reaching
  that limit is logged as a warning. The limit is also the most the table can shrink per run, so keep it above the
  number of observed reactions ingested per day, or the backlog never shrinks. Both values must be at least 1,
  otherwise the service does not start. The same run then deletes the ids of the reaction reports received before
  yesterday, with the same batch size and limit
- aggregated-data housekeeping: deletes daily aggregates older than `statistics-period-in-days`
- graph refresh: rebuilds the in-memory graph from reactions observed within the same statistics window

The three jobs that write hold a ShedLock, so exactly one instance performs each of them. The graph
refresh does **not**, and must not: the graph is held per JVM and rebuilding it writes nothing, so a
lock would leave every instance but the one that won it serving the graph it built while starting - see
[Architecture](architecture.md).

## Related

- [Getting started](getting-started.md)
- [Architecture](architecture.md)
- [REST API](rest-api.md)
- [Reaction reports over HTTP](reaction-reports.md)
- [MCP server](mcp.md)
- [Testing and local development](testing.md)
