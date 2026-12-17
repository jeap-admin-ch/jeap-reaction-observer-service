# REST API

This page summarises the API surface verified in `jeap-reaction-observer-web`. All endpoints live under the servlet
context path, which defaults to `/jeap-reaction-observer`.

## Authentication and authorization

The API accepts **OAuth2 bearer tokens only**. Each token must carry the semantic role
`<system-name>_@reactions_#read` to access read endpoints, `<system-name>_@reactions_#write` to trigger
aggregation, or `<system-name>_@reactions_#report` to [report reactions](reaction-reports.md). Each role allows
its own endpoints only: `read` and `write` do not allow reporting, and `report` does not allow reading. HTTP Basic
credentials are not supported.

The authorization server issuer and system name are required; the service refuses to start without either.
See [Configuration](configuration.md#api-security).

The semantic role has **no tenant part**: a tenant says which mandant may exercise a role, and there is no such
division here - a system's subgraph carries the messages of other systems by construction, and a consumer that
documents a landscape reads every system of it.

The controller methods enforce those roles with jEAP semantic checks, for example
`@PreAuthorize("hasRole('reactions', 'read')")`. `ReactionsApiRoleCoverageTest` fails the build if an API
handler lacks one of the read/write/report checks.

**No CSRF token is needed.** The API is stateless and authenticated per request, so its filter chain disables
CSRF protection. It handles bearer tokens directly rather than leaving them to the starter's default chain,
which enables CSRF with a cookie repository.

## Endpoints

| Method | Path                                    | Role  | Behaviour                                                                                                  |
|--------|-----------------------------------------|-------|------------------------------------------------------------------------------------------------------------|
| `GET`  | `/api/graphs`                           | read  | Returns the full in-memory reaction graph plus a fingerprint                                               |
| `GET`  | `/api/graphs/systems`                   | read  | **The index of system graphs**: every system that has a reaction, with the entity tag of its graph          |
| `GET`  | `/api/graphs/components`                | read  | **The index of component graphs**, each entry also naming the system the component's reactions came from    |
| `GET`  | `/api/graphs/messages`                  | read  | **The index of message-type graphs**, each entry listing the variants it answers with                       |
| `GET`  | `/api/graphs/systems/{systemName}`      | read  | Returns the subgraph for one producer system, or `404` if empty                                             |
| `GET`  | `/api/graphs/components/{componentName}`| read  | Returns the subgraph for one component, or `404` if empty                                                  |
| `GET`  | `/api/graphs/messages/{messageType}`    | read  | Returns one graph per variant of the given message type; the key is `messageType` or `messageType/variant`  |
| `GET`  | `/api/v2/graphs`                        | read  | **API v2**: the full reaction graph with every kind of interface, plus a fingerprint                        |
| `GET`  | `/api/v2/graphs/systems`                | read  | **API v2**: the index of system graphs                                                                      |
| `GET`  | `/api/v2/graphs/components`             | read  | **API v2**: the index of component graphs                                                                   |
| `GET`  | `/api/v2/graphs/interfaces`             | read  | **API v2**: the index of interface graphs, optionally of one type (`?interfaceType=http_request`)           |
| `GET`  | `/api/v2/graphs/systems/{systemName}`   | read  | **API v2**: the subgraph for one system, or `404` if empty                                                  |
| `GET`  | `/api/v2/graphs/components/{componentName}` | read | **API v2**: the subgraph for one component, or `404` if empty                                            |
| `GET`  | `/api/v2/graphs/interfaces/{interfaceId}` | read | **API v2**: the subgraph for one interface, or `404` if the graph has no such interface                    |
| `GET`  | `/api/components/names`                 | read  | Returns all distinct non-null component names                                                              |
| `GET`  | `/api/systems/names`                    | read  | Returns all distinct non-null system names                                                                 |
| `GET`  | `/api/statistics/last-observation-date` | read  | Returns the latest aggregated observation date per component                                               |
| `GET`  | `/api/management/aggregate-data/{date}` | write | Triggers aggregation for the given `yyyy-mm-dd` date and returns a plain-text success/error message         |
| `PUT`  | `/api/reaction-reports/{reportId}`      | report | Stores a reaction report, see [Reaction reports over HTTP](reaction-reports.md)                           |

The graph endpoints exist in two versions. The paths without a version (`/api/graphs/**`) are the **API v1**, which
is frozen: it keeps its format and shows messages only (see
[Messages only in the API v1](#messages-only-in-the-api-v1)). The **API v2** (`/api/v2/graphs/**`) shows every kind of
interface, see [API v2](#api-v2). The other endpoints (`/api/components/names`, `/api/systems/names`,
`/api/statistics/last-observation-date`, `/api/management/**`) have no version and are a contract as well: they
do not change with the version of the graph API. The input of reports is versioned by its own resource: it has no
version until its first incompatible change, which gets `/api/reaction-reports/v2/{reportId}` (see
[Versioning](reaction-reports.md#versioning)). Its OpenAPI document is the group
`reaction-observer-service-reaction-reports`.

Error answers with a body, such as `404` and `500`, carry the trace id of the request in the property `traceId`, by
which its logs and traces are found. `401` and `403` of the security filters have no body.

## The indexes, and conditional requests

Every graph resource and every index carries an `ETag` and honours `If-None-Match` with a `304 Not Modified`.

**What an index is for.** Finding out whether anything changed used to cost one request per system, per
component and per message type - and the fingerprint that answers the question sits *inside* the payload. An
index answers it in one call: it lists what is **available** (rather than what changed, which would make
"unchanged" and "gone" indistinguishable) with the entity tag of each graph, so a consumer knows what to fetch
before it asks.

The entity tag of an index entry is **the same string** the graph resource answers with, so the comparison
needs no request. The `path` carries the servlet context path, so it can be fetched as it stands:

```json
{
  "entries": [
    {
      "name": "orders-intake",
      "system": "orders",
      "etag": "\"sha256:6b2f…\"",
      "path": "/jeap-reaction-observer/api/graphs/components/orders-intake"
    }
  ]
}
```

Only names whose graph is **not empty** are listed, so an entry never points at a `404`. Note that
`/api/systems/names` and `/api/components/names` are different: they answer every name that ever had a
reaction identified, including those whose reactions have not been observed within the statistics period.

A tag is `"sha256:<hex>"`. For a graph it is the fingerprint the body also carries - computed over the
canonicalized graph, so it names the graph rather than the exact bytes; for an index it is the hash of the
bytes written. The tags of all variants of a message type are combined into one, because that resource
answers all of them at once: a variant appearing or disappearing moves it.

Both the tags and the indexes come from a snapshot built when the graph is refreshed: the index payloads are
serialized and tagged there, once, so serving an index writes bytes that already exist and answering `304` -
to an index or to a graph - writes none and extracts nothing. A graph resource that does answer with a body
extracts its subgraph, but takes the fingerprint from the snapshot rather than computing it again.

Every handler reads that snapshot **once** per request, so the tag and the body always describe the same
graph even when a refresh lands in between.

The API v2 works the same way, with entity tags of its own: a fingerprint is computed per version over the
representation that version serves, so the tag of a v1 graph and the tag of the v2 graph of the same system
differ and change independently. The tag of a v2 graph covers everything the v2 says about a reaction, also its
status, its reaction model version, the last day it was observed on and the edges to its predecessors. It
therefore moves with every refresh after a day on which one of its reactions was observed, which usually is once
a day: a consumer would otherwise keep working with the day of yesterday. The tags of the v1 do not move with any
of this.

## Graph shape of the API v1

`GraphController` returns `GraphWithFingerprintDto`, which wraps:

- `graph.nodes`: message nodes and reaction nodes (see [Messages only in the API v1](#messages-only-in-the-api-v1))
- `graph.edges`: trigger and action edges
- `fingerprint`: a canonical-JSON-based hash for change detection

The graph DTO distinguishes:

- message nodes by message type and optional variant, with distinct ids for different Kafka topics since
  13.4.0 (see [Message identity across Kafka topics](#message-identity-across-kafka-topics))
- reaction nodes by id, component name and an optional `median`
- trigger edges with an optional `median`
- action edges without the median field

The `median` is counted per reaction - the median of its daily observation counts within the statistics
window - so a reaction node and every trigger edge into it carry the same number. It is on the node as well
because a reaction that no message triggered has no trigger edge to carry it, and such a reaction is still
observed and counted.

## Messages only in the API v1

The API v1 shows what model version 1 of the reaction observer library observes: messages. Libraries can report
other interfaces as well (HTTP requests, and types this service does not know yet), and the v1 hides them from its
consumers with the same format as before:

- interfaces that are not messages (any type other than `event` and `command`) are removed, with their edges
- reactions left without any message are removed, e.g. a reaction triggered by an HTTP request with no message
  action
- reactions triggered by something other than a message are shown without a trigger, with their message actions

The indexes, entity tags and fingerprints are all computed over this view, and every edge of the v1 still points
to a `MESSAGE` node. A component or system whose reactions have no message part has no v1 graph (`404`) and is not
in the indexes.

This applies to the graph endpoints only. `/api/components/names`, `/api/systems/names` and
`/api/statistics/last-observation-date` are not filtered: a component with only HTTP reactions is listed there and
shown as recently observed, although its graph answers `404`.

These consequences are accepted:

1. Where model version 1 reported one action-only reaction per message (`→ A`, `→ B`), the v1 shows one reaction
   without a trigger and with several actions (`→ {A, B}`) after the component upgrades the library.
2. Actions of failed HTTP requests that model version 1 counted although they were rolled back (phantom actions)
   are no longer shown.
3. For an upgraded component, its old and new reactions are shown side by side until the old ones fall out of the
   statistics window, as with any change of reaction ids.
4. The median of a reaction is computed over its days of observation within the window only. After an upgrade on
   day 10, the old reaction shows the median of days 1 to 10 and the new one the median of days 10 to 30, both at
   the full daily value although the daily total was never doubled; only on the day of the upgrade are the counts
   split between the two.

## API v2

The API v2 serves the graph as the service holds it: reactions with messages, HTTP operations and interfaces of
types the service does not know. The version of the API is not the same as the reaction model version: a new API
version is only needed for an incompatible change of this contract, not for a new reaction model version,
a new interface type or a new way to present one.

### Graph shape

```json
{
  "graph": {
    "nodes": [
      { "nodeType": "MESSAGE", "id": "I11", "interfaceType": "event", "fqn": "OrderSubmittedEvent",
        "messageType": "OrderSubmittedEvent", "variant": null, "topic": null },
      { "nodeType": "MESSAGE", "id": "I12", "interfaceType": "event", "fqn": "OrderCheckedEvent/eu",
        "messageType": "OrderCheckedEvent", "variant": "eu", "topic": null },
      { "nodeType": "HTTP_OPERATION", "id": "I14", "interfaceType": "http_request",
        "fqn": "partner-service GET /api/partners/{}",
        "provider": "partner-service", "method": "GET", "path": "/api/partners/{}" },
      { "nodeType": "INTERFACE", "id": "I16", "interfaceType": "scheduled", "fqn": "nightly-job" },
      { "nodeType": "REACTION", "id": "R201", "component": "order-service", "system": "jme", "median": 120,
        "status": "ACTIVE", "reactionModelVersion": 2, "lastObserved": "2026-11-30" },
      { "nodeType": "REACTION", "id": "R187", "component": "order-service", "system": "jme", "median": 118,
        "status": "SUPERSEDED", "reactionModelVersion": 1, "lastObserved": "2026-11-12" },
      { "nodeType": "REACTION", "id": "R164", "component": "order-service", "system": "jme", "median": 1,
        "status": "ACTIVE", "reactionModelVersion": 2, "lastObserved": "2026-11-30" }
    ],
    "edges": [
      { "edgeType": "TRIGGER", "sourceId": "I11", "targetId": "R201" },
      { "edgeType": "ACTION", "sourceId": "R201", "targetId": "I12" },
      { "edgeType": "ACTION", "sourceId": "R201", "targetId": "I14" },
      { "edgeType": "TRIGGER", "sourceId": "I11", "targetId": "R187" },
      { "edgeType": "ACTION", "sourceId": "R187", "targetId": "I12" },
      { "edgeType": "PREDECESSOR", "sourceId": "R201", "targetId": "R187" },
      { "edgeType": "TRIGGER", "sourceId": "I16", "targetId": "R164" },
      { "edgeType": "ACTION", "sourceId": "R164", "targetId": "I12" }
    ]
  },
  "fingerprint": "6b2f…"
}
```

**Nodes.** A node is a reaction or an interface. Every node has an `id` and a `nodeType`, and besides them the
fields of its kind only: a reaction has neither an `interfaceType` nor an `fqn`. A field of its kind that has no
value is `null` (`variant`, `topic`).

| `nodeType`       | Kind of node                  | Fields                                                                  |
|------------------|-------------------------------|-------------------------------------------------------------------------|
| `REACTION`       | reaction                      | `component`, `system`, `median`, `status`, `reactionModelVersion`, `lastObserved` |
| `INTERFACE`      | interface                     | `interfaceType` (any type the service does not present in its own way, or a known type whose FQN cannot be parsed), `fqn` |
| `MESSAGE`        | interface that is a message   | those of an interface (`interfaceType` is `event` or `command`), and `messageType`, `variant`, `topic` |
| `HTTP_OPERATION` | interface that is an HTTP operation | those of an interface (`interfaceType` is `http_request`), and `provider`, `method`, `path` |

- `interfaceType` and `fqn` determine interface identity, for a message together with its `topic` since
  13.4.0 (see [Message identity across Kafka topics](#message-identity-across-kafka-topics)).
  The `fqn` of a message never contains the topic. Every interface node carries
  its type and FQN, whatever its `nodeType`, so that a consumer can present a node of a kind it does not know: as an
  interface.
- `provider` is the name of the component providing the HTTP operation, as the component reported it. A service
  that does not name its operations is still shown: the caller names the operation then, with a `provider`
  starting with `//` that says where the call went, its `method` and the `path` `/{*}`. Where the call went is
  the called host, followed by the context of the called service where the caller recognised one in the path
  (e.g. `//foo.bar.admin.ch` or `//foo.bar.admin.ch/foo-service`).
- `median` is the median of the daily observation counts of the reaction within the statistics window, also
  those of zero. A reaction always has it, as a number from 0: it is in a graph only if it was reported within
  the window.
- `status`, `reactionModelVersion` and `lastObserved` are described in
  [Predecessors and status](#predecessors-and-status). `lastObserved` is a date (`YYYY-MM-DD`) or `null`; the
  field is always there.

**Edges.** An edge is its `edgeType` and the ids of its two nodes. Which kind of node is at which end follows
from the type; the median is on the reaction node only. The number the v1 has on a trigger edge is the `median`
of the reaction the edge points to (`targetId`). That reaction is always part of the same response: a `TRIGGER`
or `ACTION` edge has a reaction at one of its ends, and a view selects whole reactions. A `PREDECESSOR` edge has
a reaction at both ends and is part of a response only if both reactions are. So every edge of a response has
both its nodes in it.

| `edgeType`    | `sourceId` | `targetId`                                   |
|---------------|------------|----------------------------------------------|
| `TRIGGER`     | interface  | reaction                                     |
| `ACTION`      | reaction   | interface                                    |
| `PREDECESSOR` | reaction   | a reaction that may be how an earlier reaction model version reported the same behaviour; only in a response that has both reactions |

**Ids.** An id is a prefix for the kind of node and a number: `I14` is an interface, `R201` a reaction. An id is
unique within a response (in the v1 an interface and a reaction can have the same id). The prefix does not depend
on the `nodeType`, so an interface keeps its id when the service presents its type in a new way. Ids differ
between environments and may change when the database of the service is rebuilt. The activation of topic-specific
message identity in 13.4.0 gave every message node a new id once.

### Predecessors and status

When a component moves to a later reaction model version, the library sees the same behaviour in more detail and
reports it as a new reaction. Until the reaction reported before falls out of the statistics window, the same
behaviour is in the graph twice:

| Reported by model version 1                       | Reported by model version 2 for the same execution |
|---------------------------------------------------|----------------------------------------------------|
| `OrderSubmitted → {OrderConfirmed}`               | `OrderSubmitted → {OrderConfirmed, HTTP call}`     |
| `→ A1` and `→ A2`, two reactions without a trigger | `HTTP request → {A1, A2}`                          |

The v2 connects the two with a `PREDECESSOR` edge and marks the earlier one as presumably superseded once the new
one was observed on a later day.

**`PREDECESSOR` edge.** It points from a reaction (the successor) to a reaction of the same component (the
predecessor) and says: the predecessor has a structure an earlier model version would have reported for the
successor - the successor without what that model version does not observe - and every count of the predecessor
within the statistics window is known to come from such a model version. Without the trigger, an earlier model
version reported each remaining action as a reaction of its own, so a successor can have several predecessors.

- The edge is a possible assignment by structure. It is not a proof that the predecessor shows the same
  execution, and it does not say that the predecessor is outdated. A consumer may label it as "possible earlier
  view of a model version".
- The structures are compared exactly: the same component, the same trigger and the same set of actions, each
  with the same interface and everything else the library observed of it, e.g. the topic of a message.
  Similarity does not count.
- A reaction that a later model version counted with exactly its structure within the window is a variant of its
  own and not a predecessor: e.g. an order paid with a voucher that does not call the payment service.
- All `PREDECESSOR` edges come from a change of the reaction model version, and this stays so: an edge between
  reactions for any other reason gets an `edgeType` of its own.
- Edges and status are derived anew with every refresh and from the stored data alone. There is nothing to
  configure.

**`status`.** `SUPERSEDED` means presumably superseded: the reaction has a `PREDECESSOR` edge pointing to it from
a reaction that was last observed on a later day than itself. One such successor is enough, whatever the other
successors of the reaction say. Every other reaction is `ACTIVE` - also a predecessor none of whose successors
was last observed on a later day: one that was last observed on the same day as they were, as on the day of an
upgrade, and one that is observed again afterwards, e.g. after a rollback. `SUPERSEDED` is a presumption from
structure, model versions and days of observation, not a proof that the reaction no longer occurs.

**`lastObserved`** is a fact: the last day within the statistics window on which the reaction was counted with a
count greater than zero. The day of a count is the day on which its reporting interval began, in the time zone
of the service; for an interval across midnight the execution itself may have been on the next day. A count of
zero says that the reaction was reported, not that it was executed: a reaction that was only reported with
counts of zero within the window is in the graph with a `median` of 0, is `ACTIVE`, has no `PREDECESSOR` edge
and has `null` as `lastObserved`.

**`reactionModelVersion`** is the reaction model version of the day `lastObserved`: the highest one among the
counts of that day that were greater than zero. Where that is not known - the reaction has no `lastObserved`, or
the day was aggregated by a version of the service that did not record it - it is the model version of the last
identification of the reaction. It is for presentation:

- `1` does not say "there was no HTTP call" but "HTTP requests were not observed".
- The edges look at the whole window instead: a reaction can show `1` and still be no predecessor, because a
  later model version counted it earlier within the window, e.g. before a rollback.

**What is not connected.** A reaction also gets a new id when only the name of an action changes within the
same model version: a called service starts to name its operations, a target changes its address, a provider
renames an operation, a message moves to another topic. The reports only say that one action stopped and another
one started, not that they are the same call. Such reactions are not connected with each other, and the change
does not make either of them `SUPERSEDED`: both are shown until the old one falls out of the statistics window,
and from the day after the change on `lastObserved` tells which one stopped.

**Limits a consumer should know.**

- A valid variant that looks exactly like the earlier view - the same messages without the HTTP part, e.g. the
  order paid with a voucher, or a message a service sends from an HTTP endpoint and from a scheduler - cannot be
  told from it until the later model version has counted it. Until then it is `SUPERSEDED` whenever the reaction
  with the HTTP part was last observed on a later day, at most for the length of the statistics window after the
  upgrade. This is why hiding `SUPERSEDED` reactions should be marked and reversible (see the contract for
  consumers).
- While instances of both model versions run side by side with different load, the status of the earlier
  reaction can change from day to day. A status can also change without new data, when a count leaves the
  window.
- A predecessor appears in a view only together with its successor and the edge, with one exception: the view
  of a system, when the two reactions are stored with different systems.
- The earlier views assume that an HTTP request is handled as the outermost trigger of its thread. Where a
  service handles an HTTP request within the handling of a message, the earlier reaction is not connected. A
  reaction of another flow of the component that looks like the earlier view - e.g. the same message sent without
  a trigger by a scheduler - is connected instead. Until the later model version has counted it, it is
  `SUPERSEDED` under the same condition as the valid variant of the first limit.

### Views

A view always selects **whole** reactions: all of them, those of a system, of a component, or of an interface.
A reaction is in the view of an interface if the interface is its trigger or one of its actions, and it is
shown with its trigger and all its actions, whatever type they are. The view of an interface goes one level, as
the message graphs of the v1 do: a reaction that is only connected to one of the neighbouring interfaces is not
part of it.

A `PREDECESSOR` edge is part of a view if both its reactions are, and it never pulls a reaction into a view. The
graph of all reactions and the graph of a component therefore have every edge. The graph of an interface has
the edge if both reactions have the interface: the graph of a message both reactions send has it, the graph of
an HTTP operation only the successor calls has the successor alone.

There is no filter by interface type on graphs. It would either leave out reactions, or show reactions without
some of their actions that then look alike although they are counted separately. Hiding interfaces is up to the
consumer presenting the graph.

### Indexes

The indexes of systems and components have the form of the v1. The index of interfaces lists every interface of
the graph, ordered by type, FQN and topic, and can be restricted to one type with `?interfaceType=…` (matched exactly;
a type without interfaces answers an empty index):

```json
{
  "entries": [
    {
      "id": "I14",
      "interfaceType": "http_request",
      "fqn": "partner-service GET /api/partners/{}",
      "topic": null,
      "etag": "\"sha256:6b2f…\"",
      "path": "/jeap-reaction-observer/api/v2/graphs/interfaces/I14"
    }
  ]
}
```

An entry has the `topic` of a message, `null` when it is unknown or the interface is no message. A message whose
FQN cannot be parsed is listed as a generic interface without its topic. A consumer takes
the `path` of an interface graph from the index and does not build it. The v2 has no path for
messages: a message is an interface of the type `event` or `command`, and each variant/topic combination is an
interface with a graph of its own.

### Contract for consumers

The v2 is extended without a new version by adding node types, edge types, fields and values. A consumer
therefore has to:

1. Treat a node with an unknown `nodeType` and the field `interfaceType` as an interface, and present it with its
   `interfaceType` and `fqn` rather than dropping it. The same holds for an unknown `interfaceType`.
2. Resolve edges with `sourceId` and `targetId`, and ignore edges with an unknown `edgeType`.
3. Ignore unknown fields, and treat an unknown `status` as unknown.
4. Present the `status`. How is up to the consumer; the recommendation is to hide `SUPERSEDED` reactions by
   default, with a hint that reactions are hidden, and to show them on request, rather than to drop them. Only
   marking them is just as valid. `SUPERSEDED` always means presumably superseded, see
   [Predecessors and status](#predecessors-and-status). A `PREDECESSOR` edge names a possible earlier view of a
   reaction model version, not a lasting reference; the v2 gives no reason with an edge, as there is one source
   of such edges.
5. Not store ids and paths for long, but take them from the indexes. To compare between environments or to keep
   an anchor of its own, use `interfaceType`, `fqn` and, for a message, `topic` for an interface, and the
   component and the trigger (its anchor as an interface) for a reaction group, i.e. the reactions of a component with the same trigger. A
   single reaction has no such anchor: with other actions it is another reaction.
6. Detect changes with the indexes and entity tags.
7. Decide the kind of an interface by its `interfaceType`, not by its `nodeType`, e.g. when hiding interfaces:
   the `nodeType` of an interface type changes when the service presents the type in a new way. When hiding
   interfaces, the recommendation is to keep a reaction whole - neither dropping it nor merging it with a
   reaction that then looks alike - and to mark that it has hidden interfaces.
8. Read the `provider` of an HTTP operation as the name of a component unless it starts with `//`. A `provider`
   starting with `//` says that the caller named the operation because the called service did not: the value
   then is where the call went - the called host, followed by the context of the called service where the
   caller recognised one (e.g. `//foo.bar.admin.ch` or `//foo.bar.admin.ch/foo-service`) - and the `path` is
   `/{*}`. Read the value as a whole: what follows the host is not necessarily the name of a component. Such an
   operation
   - shows a target that was called, not a provider known for sure - the host may be a gateway - and does not
     prove that the call arrived;
   - has an FQN that is specific to the environment, and is no anchor between environments (rule 5);
   - is provisional: once the called service names its operations, they take its place. The reaction observed
     until then is not connected to the new one: both are shown until the old one falls out of the statistics
     window, and from the day after the change on `lastObserved` tells which one stopped.

## Message identity across Kafka topics

:::info Active since 13.4.0

Release 13.3 still has one node per message type and variant. Since 13.4.0, message node ids are topic-specific.
Stored reactions are moved to topic-specific nodes in the activation migration, using their stored topic
properties. This gives every message node a new id, also a message seen on one topic only; consumers reload ids
from the indexes. Existing graph caches reflect these assignments after their next refresh.

:::

Both API versions export different node ids for the same message type
and variant on different topics. Edges reference these ids; consumers must not merge nodes by message type and variant alone.
API v2 message nodes additionally expose `topic` (null when unknown). API v1 retains its existing JSON shape;
the topic distinction is represented by node ids. Missing or empty topics never match a known topic.

Message-type/variant resources in v1 include all matching topic-specific nodes without connecting them just
because their names match. Interface resources in v2 address one interface id, hence one topic. Actually
observed reactions between topics remain in the graph.

The `fqn` of an API v2 message node stays `<messageType>[/<variant>]`; the service stores the topic as part of
the identity, but never exposes it in the FQN. API v2 exposes the topic only in `topic` (`null` when
unknown), so two message nodes can have the same `interfaceType` and `fqn` and differ in `topic`.

## OpenAPI

`OpenApiConfig` registers three Springdoc groups and describes the API as bearer-token secured. The resources that
require a role - of the API v1, the API v2 and those without a version - name the security scheme `OIDC`, which the
jEAP swagger starter registers for the configured authorization server, so that Swagger UI can log in for them.
If Swagger UI is enabled in the surrounding deployment, it reflects these groups:

- `reaction-observer-service-api`: the API v1 and the endpoints without a version
- `reaction-observer-service-api-v2`: the API v2
- `reaction-observer-service-reaction-reports`: the [input of reaction reports](reaction-reports.md)

Each group has the version of its API, `1.0.0`, `2.0.0` and `1.0.0`.

In the group of the v2, `nodeType`, `edgeType`, `interfaceType` and `status` are described as text with their
known values in the description, not as enumerations. The fields that are `null` when they have no value are
described with `null` as a type of theirs: `variant`, `lastObserved` (a date otherwise), and `system` of an entry
of a graph index, which is `null` in the index of systems. The `median` of a reaction is required and a number. The kinds of node are schemas that
extend each other as in the table above (`NodeV2Dto`, extended by `ReactionNodeV2Dto` and `InterfaceNodeV2Dto`,
the latter extended by `MessageNodeV2Dto` and `HttpOperationNodeV2Dto`), and the nodes of a graph are described as
`NodeV2Dto`:

- its discriminator maps every known `nodeType` to the schema of its kind
- its extension `x-jackson-default-impl` names `InterfaceNodeV2Dto` as what a node with any other `nodeType` is
  read as

A client generated from the document therefore has a class or a type of its own for each kind of node known
today. How it reads a kind added later depends on the generator, and the contract for consumers requires an
interface. Checked with a node of an unknown `nodeType`:

- The Java client (`restclient`) of the OpenAPI generator 7.27.0 reads it as an `InterfaceNodeV2Dto`: the
  generator takes the Jackson default implementation of the generated node class from the extension.
- TypeScript generators that generate types and leave the response as it is pass it on with all its fields, to be
  read as an interface where the consumer tells the kinds apart: `@hey-api/openapi-ts` 0.99.0,
  `swagger-typescript-api` 13.14.0, `openapi-typescript` 7.13.0, and `typescript-axios` and `typescript-angular` of
  the OpenAPI generator 7.27.0. `openapi-typescript` leaves the value of `nodeType` out of the type of an HTTP
  operation.
- `typescript-fetch` and `typescript` of the OpenAPI generator 7.27.0 convert the response and keep only `id` and
  `nodeType` of it. A model template that returns the schema named by the extension for an unmapped `nodeType`
  restores the interface (checked with `typescript-fetch`).
- `orval` 8.46.0 does not generate usable types for `MessageNodeV2Dto` and `HttpOperationNodeV2Dto`, whatever the
  `nodeType`: `InterfaceNodeV2Dto` is a kind of its own and what the two extend.

None of them rejects the node. With any other generator, check that it neither rejects a node with an unknown
`nodeType` nor drops its `interfaceType` and `fqn`; otherwise give the client its fallback by other means.

A generator is not required. A client written by hand or generated by an AI from the OpenAPI document and the
contract for consumers reads the nodes just as well, and can follow the contract where a generator only knows the
document.

## Related

- [Architecture](architecture.md)
- [Configuration reference](configuration.md)
- [Testing and local development](testing.md)
