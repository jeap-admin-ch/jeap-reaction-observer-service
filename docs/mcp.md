# MCP server

The optional module `jeap-reaction-observer-mcp` lets AI agents ask a reaction observer which reactions the
components of its stage execute, how they are connected and how often they occurred, via the
[Model Context Protocol](https://modelcontextprotocol.io) (MCP). It builds on the
[jEAP MCP starter](https://github.com/jeap-admin-ch/jeap-spring-boot-mcp-starter), which provides the MCP endpoint
(Spring AI, `SYNC`, `STATELESS`, Streamable HTTP), OAuth2 authentication, execution limits, a stable error contract
and metrics.

The MCP endpoint is an addition to the [REST API](rest-api.md), which the module does not change.

## Tools

| Tool                       | Purpose                                                                                                                  |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------ |
| `get_observer_status`      | The components the observer knows on its stage, whether they are in the graph, and the windows the count tools accept    |
| `get_reaction_graph`       | The reactions of a system, a component or around an interface, with their triggers, actions, predecessors and successors |
| `find_interfaces`          | Search the events, commands, HTTP operations and other interfaces of the graph by a part of their name                   |
| `find_causes`              | Walk upstream from a reaction or an interface: which reactions emit its trigger, what triggers those, ...                |
| `find_reactions`           | Walk downstream from an interface or a reaction: which reactions it triggers, what their actions trigger, ...            |
| `get_reaction_frequencies` | Sum, median, maximum or daily values of the daily counts of an explicit window of days                                   |
| `get_recent_counts`        | The raw counts of today, which are not aggregated yet, in buckets of 5 minutes to one hour                               |
| `find_changes`             | The reactions that stopped, were replaced, are new or came back around a given day, e.g. a deployment                    |

The graph tools (`get_reaction_graph`, `find_interfaces`, `find_causes`, `find_reactions`) read the graph the service
holds in memory, the one the REST API serves; it is rebuilt at startup and once a day (see
[Read path](architecture.md#read-path)). The count tools and `get_observer_status` read the database. Every tool is
read-only.

### Stage, ids, sources and freshness

- **One stage per server.** A reaction observer runs once per stage, and so does its MCP server. The count tools take
  the stage as a required parameter (`stage`), so that an agent never reads the numbers of one stage as those of
  another; a call naming another stage fails with `STAGE_NOT_SERVED`. The stage is the one set in
  `jeap.reaction.observer.mcp.stage`, compared ignoring case.
- **Ids are ids of the stage.** Reactions are `R<number>`, interfaces `I<number>`, as in the API v2. They are database
  ids and differ between stages.
- **Names.** A system is matched ignoring case, a component exactly. They are the names the components report, which
  are meant to be those of the architecture repository. Systems are also grouped and sorted ignoring case; a grouped
  entry shows the spelling most of its reactions report. An unknown system or component fails with
  `SYSTEM_NOT_FOUND` or `COMPONENT_NOT_FOUND`.
- **Several values in one call.** `system` and `component` - and `reaction` in `get_reaction_frequencies` and
  `get_recent_counts` - take up to 50 comma-separated values, e.g. `component=orders-service,billing-service` or
  `reaction=R201,R305`, and stand for all of them. A single value works as before; the answer echoes several values
  comma-joined, e.g. `"orders-service,billing-service"`. A parameter of only commas is rejected. `interfaceRef` takes
  one interface, because an FQN can contain a comma.
- **Interfaces.** Wherever a tool takes `interfaceRef`, it accepts an interface id (`I14`), the FQN as it was reported
  (matched ignoring case, e.g. `ch.example.OrderCreatedEvent/v2` or `orders-service GET /api/orders/{id}`), or the
  name of a message type, which stands for all its variants. `interfaceType` narrows an ambiguous name to one
  observation type, e.g. `event`, and is rejected without `interfaceRef`; only `find_interfaces` takes it as a filter
  of its own.
- **Topics.** A message sent on several Kafka topics is one interface per topic (see
  [Message identity across Kafka topics](architecture.md#message-identity-across-kafka-topics)). Every interface of a
  message carries its `topic`, `null` when it is unknown; its FQN and its message type stand for all its topics.
- **Superseded reactions.** When a component moves to a later reaction model version, a reaction can be reported
  anew; the earlier one gets the status `SUPERSEDED` (see [Lineage and status](architecture.md#lineage-and-status)).
  The graph tools leave such reactions out unless `includeSuperseded` is `true`, and say how many they left out.
- **`source`.** Every result carries a `source` with the server name, the stage, the time zone of the days, when the
  result was produced, when the graph was built and the first day of its window, and - for the count tools - the
  days with daily counts (`aggregatedDays`) and from when the raw counts are complete (`rawCountsFrom`).
- **Paging.** Results with lists carry `total` and `nextOffset`; while `nextOffset` is set, calling again with
  `offset = nextOffset` returns the next page.

### `get_observer_status`

| Parameter         | Description                             |
| ----------------- | --------------------------------------- |
| `system`          | Only components of this system          |
| `component`       | Only this component                     |
| `offset`, `limit` | Paging, `limit` `1`-`200`, default `50` |

Per component: its system, the number of reactions ever identified for it, how many of them are in the graph, the
last day one of them was counted and whether it is in the graph at all. A component that is not in the graph reported
no reaction within the statistics window. The result also tells the number of reactions and interfaces in the graph
and the highest reaction model version this observer supports (`releasedReactionModelVersion`).

### `get_reaction_graph`

| Parameter                             | Description                                                 |
| ------------------------------------- | ----------------------------------------------------------- |
| `system`, `component`, `interfaceRef` | Exactly one of them: the subject                            |
| `interfaceType`                       | The observation type of `interfaceRef`                      |
| `includeSuperseded`                   | Also return superseded reactions, default `false`           |
| `offset`, `limit`                     | Paging over the reactions, `limit` `1`-`500`, default `100` |

Every reaction has its trigger and actions as interface ids, its predecessors and successors with their status, its
median and the day it was last observed. The interfaces of the page are listed once in `interfaces`. For an
interface, the reactions it triggers and those acting on it are returned.

### `find_interfaces`

| Parameter             | Description                                                                          |
| --------------------- | ------------------------------------------------------------------------------------ |
| `query`               | A part of the FQN, of the message type or of the topic, ignoring case                |
| `interfaceType`       | Only interfaces of this observation type                                             |
| `system`, `component` | Only interfaces the reactions of this system or component are triggered by or act on |
| `offset`, `limit`     | Paging, `limit` `1`-`200`, default `50`                                              |

All parameters are optional and combined with AND. Every interface comes with the number of active reactions emitting
it and triggered by it, and their components. An HTTP operation the caller named, because the called service did not
report it, has `callerNamed: true`; its provider is where the call went rather than a component.

### `find_causes` and `find_reactions`

| Parameter                  | Description                                                           |
| -------------------------- | --------------------------------------------------------------------- |
| `reaction`, `interfaceRef` | Exactly one of them: where the walk starts                            |
| `interfaceType`            | The observation type of `interfaceRef`                                |
| `depth`                    | How many steps to walk, `1`-`5`; default `2` upstream, `1` downstream |
| `includeSuperseded`        | Also walk through superseded reactions, default `false`               |

`find_causes` walks upstream. Step 1 is the trigger of the reaction (or the interface itself) with the reactions that
emit it, step 2 the triggers of those reactions, and so on. A walk ends at a dead end:

| Dead end               | Meaning                                                                                                                                                          |
| ---------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `NO_PRODUCER_OBSERVED` | No reaction on this stage was observed to emit the interface: it comes from outside, from a component that does not report, or was not emitted within the window |
| `ACTION_ONLY_REACTION` | The reaction has no trigger, e.g. a scheduled job                                                                                                                |
| `DEPTH_LIMIT`          | The walk would go on beyond `depth`                                                                                                                              |

`find_reactions` walks downstream: step 1 are the reactions the interface triggers (for a reaction: those its actions
trigger), with their actions, step 2 the reactions those actions trigger, and so on. Its dead ends are
`NO_CONSUMER_OBSERVED` (no reaction on this stage is triggered by the interface) and `DEPTH_LIMIT`. Both tools visit
each node once and stop after 300 nodes with `truncated: true`.

### `get_reaction_frequencies`

| Parameter                                                          | Required | Description                                               |
| ------------------------------------------------------------------ | -------- | --------------------------------------------------------- |
| `stage`                                                            | yes      | The stage the question is about                           |
| `from`, `to`                                                       | yes      | The window, whole days, both inclusive, e.g. `2026-11-01` |
| `aggregation`                                                      | yes      | `SUM`, `MEDIAN`, `MAX` or `DAILY`                         |
| `groupBy`                                                          | no       | `REACTION` (default), `COMPONENT` or `SYSTEM`             |
| `system`, `component`, `reaction`, `interfaceRef`, `interfaceType` | no       | Filters, combined with AND                                |
| `offset`, `limit`                                                  | no       | Paging, `limit` `1`-`200`, default `50`                   |

There is no default window: the window must lie within the days with daily counts (`source.aggregatedDays`), which
end yesterday; otherwise the call fails with `WINDOW_NOT_AVAILABLE`. Today's counts are in `get_recent_counts`. This
holds even when the aggregation of today has been triggered by hand: no tool reads the count of a day that is not over
as that of a whole day.

A day without a count is not a day with zero executions. Every entry therefore tells on how many days it was

| State           | Meaning                                                                      |
| --------------- | ---------------------------------------------------------------------------- |
| `COUNTED`       | Counted above zero                                                           |
| `REPORTED_ZERO` | Reported with a count of zero: the component ran, the reaction did not occur |
| `NOT_REPORTED`  | Not reported on a day other reactions were counted on                        |

The median is taken over the reported days. With `DAILY`, every entry lists its days with their state, count and
reaction model version. Grouped entries sum the counts of their reactions per day first. `missingDays` lists the days
of the window without any daily count, e.g. because the aggregation did not run on them. `caveats` warn of
`DUPLICATE_AGGREGATION` (a day aggregated more than once; its highest count is used) and `MODEL_VERSION_CHANGED` (a
reaction changed its reaction model version within the window, which can split one behaviour into several
reactions).

### `get_recent_counts`

| Parameter                                                          | Required     | Description                                                                    |
| ------------------------------------------------------------------ | ------------ | ------------------------------------------------------------------------------ |
| `stage`                                                            | yes          | The stage the question is about                                                |
| `from`                                                             | yes          | Start of the window, a timestamp with offset, e.g. `2026-12-04T08:00:00+01:00` |
| `to`                                                               | no           | End of the window, exclusive, default now; at most 48 hours after `from`       |
| `bucket`                                                           | no           | `5m`, `15m` (default) or `1h`, aligned to `from`                               |
| `groupBy`                                                          | no           | `REACTION` (default), `COMPONENT` or `SYSTEM`, summed per bucket               |
| `system`, `component`, `reaction`, `interfaceRef`, `interfaceType` | at least one | Filters, combined with AND                                                     |
| `offset`, `limit`                                                  | no           | Paging, `limit` `1`-`100`, default `20`                                        |

The raw counts are kept for today, and for yesterday until the housekeeping of the night
(`jeap.reaction.observer.service.housekeeping-observed-reactions-cron-expression`). That job may stop at its maximum
number of deletions and leave a day partly deleted, so the window starts at what the job keeps complete rather than at
the oldest count stored: the start of yesterday until the job's first run today, the start of today after it, and the
oldest stored day when the job is switched off. `from` must not lie before that (`source.rawCountsFrom`); on a stage
without any raw count, a window from then on is simply empty. A bucket has the count, the number of reports (one per
instance and reporting interval, so reports with a count of zero are a real zero) and the executions with an action
the component could not identify. A bucket without any report is left out; one that is not complete yet is `partial`.
`lastReportAt` and `lastCountedAt` tell when the component last reported the reaction and when it was last counted
above zero.

### `find_changes`

| Parameter             | Required | Description                                                                         |
| --------------------- | -------- | ----------------------------------------------------------------------------------- |
| `stage`               | yes      | The stage the question is about                                                     |
| `since`               | yes      | The day of the change, e.g. the day of a deployment                                 |
| `kinds`               | no       | Comma-separated `STOPPED`, `REPLACED`, `NEW`, `RESUMED`; default all                |
| `system`, `component` | no       | Filters                                                                             |
| `minPriorDays`        | no       | Counted days before `since` a reaction needs to be `STOPPED`, `1`-`20`, default `3` |
| `offset`, `limit`     | no       | Paging, `limit` `1`-`200`, default `50`                                             |

`since` must lie after the first and on or before the last day with daily counts. The kinds of changes:

| Kind       | The reaction                                                                                                                                                                                         |
| ---------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `STOPPED`  | was counted on at least `minPriorDays` days before `since`, no longer from `since` on, and its usual gap - the longest gap between two counted days before `since` - has passed since its last count |
| `REPLACED` | stopped like that, and is superseded; `successors` lists the reactions that presumably replace it                                                                                                    |
| `NEW`      | was first counted on or after `since` and identified on or after `since`                                                                                                                             |
| `RESUMED`  | was first counted within the window on or after `since`, but identified before                                                                                                                       |

A stopped reaction has `componentStillReporting`: `false` means the whole component reported nothing since then - it
may have been stopped, removed or have stopped reporting. A new reaction has `possibleRenameOf` when a stopped
reaction of the same component with the same trigger ended when it started, e.g. because its actions changed. Every
entry has `medianBefore`, the median of its reported days before `since`. A change is a hint where to look, not
proof of a fault: a reaction also stops when its trigger stops.

### Errors

A failed call returns the code in its result; besides the codes of the jEAP MCP starter (`TIMEOUT`,
`CAPACITY_EXCEEDED`, `INTERNAL_ERROR`, ...), the tools use:

| Code                                        | Meaning                                                                                   |
| ------------------------------------------- | ----------------------------------------------------------------------------------------- |
| `INVALID_PARAMETER`                         | A parameter is malformed or out of range, or the combination of parameters is not allowed |
| `SYSTEM_NOT_FOUND`, `COMPONENT_NOT_FOUND`   | No reaction was ever identified for this system or component                              |
| `INTERFACE_NOT_FOUND`, `REACTION_NOT_FOUND` | The graph has no such interface or reaction                                               |
| `STAGE_NOT_SERVED`                          | The server observes another stage; the message names it                                   |
| `WINDOW_NOT_AVAILABLE`                      | The window lies outside the counts that are kept                                          |
| `SOURCE_UNAVAILABLE`                        | The database could not be read; the call can be retried                                   |

A required parameter that is missing is rejected by the MCP server before the tool runs.

## Security

The tools are open to every caller: requests without a token reach the endpoint (`jeap.mcp.security.anonymous-access`
is `true` by default), and every tool permits every caller. A token that is sent is still validated, so an expired or
foreign token is answered with `401`. Opening the MCP endpoint opens nothing else: the REST API keeps requiring its
roles.

The tools return what the reaction graph of the REST API shows - component, system and interface names and counts -
but not the observation properties of the reactions. To require a token after all, set
`jeap.mcp.security.anonymous-access: false`; the tools then still permit every authenticated caller.

## Setting up an instance

1. Add the module next to `jeap-reaction-observer-web` (or the instance parent), with the same version:

   ```xml
   <dependency>
       <groupId>ch.admin.bit.jeap</groupId>
       <artifactId>jeap-reaction-observer-mcp</artifactId>
       <version>${jeap-reaction-observer.version}</version>
   </dependency>
   ```

2. Set the stage the instance observes and the external URL of the MCP endpoint. The instance already is a jEAP
   OAuth2 resource server, which the REST API requires anyway:

   ```yaml
   jeap:
     reaction:
       observer:
         mcp:
           stage: PROD
     mcp:
       security:
         resource-uri: https://reaction-observer.example.ch/jeap-reaction-observer/mcp
   ```

   The service does not start with the module but without a stage. `resource-uri` must be exactly the URL the MCP
   clients connect to, including the servlet context path.

3. Route the MCP endpoint to the instance: `/<context-path>/mcp`. Per-client rate limits belong to the ingress or API
   gateway, all the more while the tools are open.

### Defaults

The module contributes the following defaults with the lowest precedence; an instance can override each of them.

| Property                                                                   | Default                                  |
| -------------------------------------------------------------------------- | ---------------------------------------- |
| `spring.ai.mcp.server.name`                                                | `reaction-observer`                      |
| `spring.ai.mcp.server.type`                                                | `SYNC`                                   |
| `spring.ai.mcp.server.protocol`                                            | `STATELESS`                              |
| `spring.ai.mcp.server.stateless.mcp-endpoint`                              | `/mcp`                                   |
| `spring.ai.mcp.server.capabilities.resource/prompt/completion`             | `false` (only tools)                     |
| `jeap.mcp.security.anonymous-access`                                       | `true` (open, see [Security](#security)) |
| `jeap.mcp.tools.<graph tool>.timeout`                                      | `5s`                                     |
| `jeap.mcp.tools.get_observer_status.timeout`                               | `10s`                                    |
| `jeap.mcp.tools.<count tool>.timeout`                                      | `10s`                                    |
| `jeap.mcp.limits.max-concurrent-calls`                                     | `8`                                      |
| `jeap.mcp.tools.<count tool and get_observer_status>.max-concurrent-calls` | `2`                                      |
| `jeap.reaction.observer.mcp.query-timeout-seconds`                         | `8`                                      |

`spring.ai.mcp.server.name` is also returned as `source.name`; give it a name per stage if agents connect to several
stages. The database reads of a call run in one read-only transaction whose timeout - `query-timeout-seconds` - the
database applies as statement timeout, so that a slow query is cancelled rather than left running after the call
timed out. The concurrency limits let the tools that read the database hold at most 8 connections together, of the
connection pool (`spring.datasource.hikari.maximum-pool-size`, 20 by default) shared with the Kafka listeners, the
REST API and the scheduled jobs. An instance that lowers the pool should lower the limits with it.

## Connecting a client

```bash
# Claude Code
claude mcp add --transport http reaction-observer-prod https://reaction-observer.example.ch/jeap-reaction-observer/mcp
```

Any MCP client that speaks Streamable HTTP can connect the same way. Add one server per stage.

## Testing

The module's integration tests run the reaction observer with the module over real HTTP, with the MCP client of
`jeap-spring-boot-mcp-starter-test`, PostgreSQL in a Testcontainer and an embedded Kafka broker - a running Docker
daemon is required (see [Testing](testing.md)).

## Related

- [REST API](rest-api.md)
- [Architecture](architecture.md)
- [Configuration reference](configuration.md)
