# Reaction reports over HTTP

Services without jEAP Messaging report their reactions to the service over HTTP. A reaction report carries the same
information as `reaction-identified-event` and `reactions-observed-event`: the counts of one closed interval, each
with the definition of its reaction where the reporter still has to report it. Reports and events are stored the
same way (see [Architecture](architecture.md#write-path)).

## Endpoint

| Item | Value |
|---|---|
| Method and path | `POST /api/ingestion/v1/reaction-reports`, under the servlet context path |
| Content type | `application/json` |
| Authentication | OAuth2 bearer token |
| Role | `<system-name>_@reactions_#report`; `read` and `write` do not allow reporting |
| OpenAPI document | Springdoc group `reaction-observer-service-ingestion-v1`, version `1.0.0`, generated from the code |
| Example payloads | `jeap-reaction-observer-web/src/test/resources/ingestion/v1/examples`, with a README of their cases |

The OpenAPI document is the contract. A report that is valid against its schema is never answered with `400`. The
value ranges and lengths of the entries are in the descriptions of the fields, not in the schema, because an entry
that breaks them is skipped rather than rejected.

## Report

| Field | Required | Rule | When broken |
|---|---|---|---|
| `schemaVersion` | yes | `1` | `400` |
| `system` | yes | not blank, at most 1024 characters; stored in lower case | `400` |
| `component` | yes | not blank, at most 1024 characters | `400` |
| `reportId` | yes | a UUID, the same in every repetition of the report | `400` |
| `timeframe.start`, `timeframe.end` | yes | timestamps with an offset, `start` not after `end` | `400` |
| `entries` | yes | an array, may be empty | `400` |

Fields the service does not know are ignored.

## Entries

| Field | Required | Rule | When broken |
|---|---|---|---|
| `reactionId` | yes | not blank, at most 2048 characters | entry skipped (`invalid_count`) |
| `reactionModelVersion` | yes | 1 to 2147483647 | entry skipped (`value_out_of_range`) |
| `count` | yes | 1 to 2147483647 | count skipped (`value_out_of_range`), the definition is still stored |
| `definition` | no | see below | definition skipped (`invalid_definition`), the count is still stored if the reaction is known |

A definition has a trigger, at least one action, or both. `definition.identifiedAt` is optional; without it, the
time of receipt is stored.

| Observation field | Required | Rule |
|---|---|---|
| `id` | yes | at most 4096 characters, computed by the reporter and stored as it is |
| `type` | yes | at most 1024 characters; `event`, `command`, `http_request` or any other value |
| `fqn` | yes | at most 1024 characters; type and stored FQN together at most 2400 bytes in UTF-8 |
| `props` | no | keys and values not null, at most 1024 characters each |

## What is stored

| Case | Result |
|---|---|
| Definition of an unknown reaction | The reaction is created |
| Definition of a known reaction | Only its reaction model version is updated |
| Several definitions of the same reaction in one report | The one with the highest reaction model version is used |
| Count of a known reaction, or of one defined in the same report | Stored with the idempotence id `http_<reportId>` |
| Count of an unknown reaction without a definition | Skipped and counted in `reaction_observer_service_unknown_reaction_counts_total` |
| Repetition of a report with the same `reportId` | The definitions are processed again, the counts are not stored again |

The definitions and the counts of a report are stored in one transaction. The day of a count is derived from the
timeframe in the same way as for the events.

## Responses

| Status | Meaning | Repeat the report |
|---|---|---|
| `204` | Stored; skipped entries are included | no |
| `400` | Invalid envelope, JSON or types; nothing is stored | no |
| `401` | No valid bearer token | no |
| `403` | The token does not have the role `report` | no |
| `413` | The body is larger than `max-report-size` | no |
| `429` | All admission permits are taken; `Retry-After` in seconds | after `Retry-After` |
| `503` | Transient database error; nothing is stored; `Retry-After` in seconds | after `Retry-After` |
| `500` | Other technical error; nothing is stored | yes |

Error responses have the type `application/problem+json`. There is no feedback per entry.

## Limits and admission

| Property | Default | Meaning |
|---|---|---|
| `jeap.reaction.observer.service.ingestion.max-report-size` | `8MB` | Largest body accepted, by `Content-Length` and while the body is read |
| `jeap.reaction.observer.service.ingestion.max-concurrent-reports` | `8` | Reports stored at a time per instance; one more is answered `429` |
| `jeap.reaction.observer.service.ingestion.retry-after` | `5s` | Value of `Retry-After`, in whole seconds rounded up |

The role, the size and the admission are checked before the body is read. The body limit of the ingress in front of
the service has to allow at least `max-report-size`. Each report being stored holds one database connection from
the pool (`spring.datasource.hikari.maximum-pool-size`, 30 by default), which the REST API, the MCP server, the
Kafka listeners and the jobs use as well.

## Metrics

| Metric | Meaning |
|---|---|
| `reaction_observer_service_skipped_report_entries_total{reason}` | Entries, definitions or counts skipped, by reason |
| `reaction_observer_service_unknown_reaction_counts_total` | Counts of unknown reactions, of both inputs |
| `http_server_requests{uri="/api/ingestion/v1/reaction-reports"}` | Requests by status, with their duration |

A report with skipped entries is logged as a warning, at most once a minute, with the component and the client id
of the token. See [Metrics](metrics.md).

## Limitations

- Two repetitions of the same report that arrive at the same moment on different replicas can both pass the check
  of the idempotence id; the deduplication is not atomic across replicas.
- A report whose entries are all skipped leaves no receipt: repeating it is processed again.
- The response does not say which entries were skipped.

## Related

- [REST API](rest-api.md)
- [Configuration reference](configuration.md#inputs)
- [Architecture](architecture.md)
- [Metrics](metrics.md)
- [Testing and local development](testing.md)
