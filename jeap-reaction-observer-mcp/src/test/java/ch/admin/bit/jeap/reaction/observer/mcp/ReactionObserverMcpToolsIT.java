package ch.admin.bit.jeap.reaction.observer.mcp;

import ch.admin.bit.jeap.mcp.test.McpTestClient;
import ch.admin.bit.jeap.mcp.test.McpTestTokens;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.ReactionCountMcpTools;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.ReactionGraphMcpTools;
import ch.admin.bit.jeap.reaction.observer.web.service.ScheduledTasksService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every tool over MCP, on a stage with two reactions: order-service reacts to OrderCreatedEvent by emitting
 * OrderShippedEvent, ten times a day; billing-service reacts to OrderShippedEvent, but stopped five days ago.
 */
class ReactionObserverMcpToolsIT extends McpIntegrationTestBase {

    private static final int PORT = TestSocketUtils.findAvailableTcpPort();
    private static final long CREATED = 1001;
    private static final long SHIPPED = 1011;
    private static final long ORDER_REACTION = 2001;
    private static final long BILLING_REACTION = 2011;

    private final JsonMapper json = JsonMapper.builder().build();
    private final LocalDate today = LocalDate.now();
    private ZonedDateTime rawCountStart;

    @Autowired
    private McpTestTokens tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private Flyway flyway;
    @Autowired
    private ScheduledTasksService scheduledTasks;

    @DynamicPropertySource
    static void server(DynamicPropertyRegistry registry) {
        serveOn(registry, PORT);
    }

    @BeforeEach
    void seed() {
        flyway.clean();
        flyway.migrate();
        OffsetDateTime identified = OffsetDateTime.now().minusDays(20);
        jdbc.update("INSERT INTO interface (id, type, fqn) VALUES (?, 'event', 'ch.example.OrderCreatedEvent')",
                CREATED);
        jdbc.update("INSERT INTO interface (id, type, fqn) VALUES (?, 'event', 'ch.example.OrderShippedEvent')",
                SHIPPED);
        reaction(ORDER_REACTION, "order-service", "orders", CREATED, identified);
        reaction(BILLING_REACTION, "billing-service", "billing", SHIPPED, identified);
        jdbc.update("INSERT INTO action (id, reaction_id, interface_id) VALUES (3001, ?, ?)", ORDER_REACTION,
                SHIPPED);
        for (int daysAgo = 10; daysAgo >= 1; daysAgo--) {
            aggregated(ORDER_REACTION, "order-service", today.minusDays(daysAgo), 10);
            aggregated(BILLING_REACTION, "billing-service", today.minusDays(daysAgo), daysAgo > 5 ? 5 : 0);
        }
        ZonedDateTime start = ZonedDateTime.now().truncatedTo(ChronoUnit.HOURS).minusHours(1);
        rawCountStart = start;
        jdbc.update("INSERT INTO observed_reaction (id, reaction_fk, idempotence_id, timeframe_start, timeframe_end, "
                        + "observation_date, count) VALUES (4001, ?, 'idempotence-1', ?, ?, ?, 3)",
                ORDER_REACTION, start.toOffsetDateTime(), start.plusMinutes(5).toOffsetDateTime(),
                start.toLocalDate());
        scheduledTasks.refreshReactionGraphInternal();
    }

    @Test
    void getObserverStatus() {
        JsonNode result = call(ReactionGraphMcpTools.GET_OBSERVER_STATUS, Map.of());

        assertThat(result.at("/source/stage").asString()).isEqualTo("DEV");
        assertThat(result.at("/source/name").asString()).isEqualTo("reaction-observer");
        assertThat(result.at("/source/aggregatedDays/from").asString()).isEqualTo(today.minusDays(10).toString());
        assertThat(result.at("/reactionsInGraph").asInt()).isEqualTo(2);
        assertThat(names(result.get("components"), "name")).containsExactly("billing-service", "order-service");
    }

    @Test
    void unknownNamesAndAnInterfaceTypeWithoutInterfaceAreRejected() {
        try (McpTestClient client = connect(tokens.withRoles())) {
            assertThat(client.call(ReactionGraphMcpTools.GET_OBSERVER_STATUS, Map.of("system", "no-such-system"))
                    .errorCode()).isEqualTo("SYSTEM_NOT_FOUND");
            assertThat(client.call(ReactionGraphMcpTools.GET_OBSERVER_STATUS, Map.of("component", "no-such-service"))
                    .errorCode()).isEqualTo("COMPONENT_NOT_FOUND");
            // A known system and a known component of another system: an empty answer, not an error
            JsonNode mismatch = json.readTree(client.call(ReactionGraphMcpTools.GET_OBSERVER_STATUS,
                    Map.of("system", "orders", "component", "billing-service")).text());
            assertThat(mismatch.at("/total").asInt()).isZero();
            assertThat(client.call(ReactionGraphMcpTools.GET_REACTION_GRAPH,
                    Map.of("system", "orders", "interfaceType", "event")).errorCode())
                    .isEqualTo("INVALID_PARAMETER");
            assertThat(client.call(ReactionCountMcpTools.GET_RECENT_COUNTS, Map.of("stage", "DEV",
                    "from", rawCountStart.toOffsetDateTime().toString(), "component", "order-service",
                    "interfaceType", "event")).errorCode()).isEqualTo("INVALID_PARAMETER");
        }
    }

    @Test
    void severalComponentsAndReactionsInOneCall() {
        JsonNode graph = call(ReactionGraphMcpTools.GET_REACTION_GRAPH,
                Map.of("component", "order-service, billing-service"));
        assertThat(graph.at("/total").asInt()).isEqualTo(2);
        assertThat(graph.at("/subject/name").asString()).isEqualTo("order-service,billing-service");

        JsonNode frequencies = call(ReactionCountMcpTools.GET_REACTION_FREQUENCIES, Map.of("stage", "DEV",
                "from", today.minusDays(10).toString(), "to", today.minusDays(1).toString(), "aggregation", "SUM",
                "reaction", "R" + ORDER_REACTION + ",R" + BILLING_REACTION));
        assertThat(names(frequencies.get("entries"), "key"))
                .containsExactly("R" + ORDER_REACTION, "R" + BILLING_REACTION);
        assertThat(frequencies.at("/query/filter/reaction").asString())
                .isEqualTo("R" + ORDER_REACTION + ",R" + BILLING_REACTION);

        JsonNode status = call(ReactionGraphMcpTools.GET_OBSERVER_STATUS, Map.of("system", "orders,BILLING"));
        assertThat(status.at("/total").asInt()).isEqualTo(2);

        try (McpTestClient client = connect(tokens.withRoles())) {
            assertThat(client.call(ReactionCountMcpTools.GET_REACTION_FREQUENCIES, Map.of("stage", "DEV",
                    "from", today.minusDays(1).toString(), "to", today.minusDays(1).toString(), "aggregation", "SUM",
                    "component", "order-service,no-such-service")).errorCode()).isEqualTo("COMPONENT_NOT_FOUND");
        }
    }

    @Test
    void getReactionGraph() {
        JsonNode result = call(ReactionGraphMcpTools.GET_REACTION_GRAPH, Map.of("system", "ORDERS"));

        assertThat(result.at("/total").asInt()).isEqualTo(1);
        assertThat(result.at("/reactions/0/reaction/id").asString()).isEqualTo("R" + ORDER_REACTION);
        assertThat(result.at("/reactions/0/reaction/median").asInt()).isEqualTo(10);
        assertThat(result.at("/reactions/0/trigger").asString()).isEqualTo("I" + CREATED);
        assertThat(names(result.at("/reactions/0/actions"), null)).containsExactly("I" + SHIPPED);
        assertThat(names(result.get("interfaces"), "fqn"))
                .containsExactly("ch.example.OrderCreatedEvent", "ch.example.OrderShippedEvent");
        assertThat(result.at("/interfaces/0").has("topic")).isTrue();
    }

    @Test
    void findInterfaces() {
        JsonNode result = call(ReactionGraphMcpTools.FIND_INTERFACES, Map.of("query", "shipped"));

        assertThat(result.at("/interfaces/0/anInterface/id").asString()).isEqualTo("I" + SHIPPED);
        assertThat(names(result.at("/interfaces/0/emittingComponents"), null)).containsExactly("order-service");
        assertThat(names(result.at("/interfaces/0/consumingComponents"), null)).containsExactly("billing-service");
    }

    @Test
    void findCausesAndReactions() {
        JsonNode causes = call(ReactionGraphMcpTools.FIND_CAUSES, Map.of("reaction", "R" + BILLING_REACTION));
        assertThat(causes.at("/steps/0/anInterface").asString()).isEqualTo("I" + SHIPPED);
        assertThat(causes.at("/steps/0/emittedBy/0/reaction/component").asString()).isEqualTo("order-service");
        assertThat(causes.at("/steps/1/deadEnd").asString()).isEqualTo("NO_PRODUCER_OBSERVED");

        JsonNode effects = call(ReactionGraphMcpTools.FIND_REACTIONS,
                Map.of("interfaceRef", "ch.example.OrderCreatedEvent", "depth", 2));
        assertThat(names(effects.get("steps"), "reaction"))
                .containsExactly("R" + ORDER_REACTION, "R" + BILLING_REACTION);
    }

    @Test
    void getReactionFrequencies() {
        JsonNode result = call(ReactionCountMcpTools.GET_REACTION_FREQUENCIES, Map.of("stage", "dev",
                "from", today.minusDays(10).toString(), "to", today.minusDays(1).toString(),
                "aggregation", "SUM", "groupBy", "COMPONENT"));

        assertThat(result.at("/entries/0/key").asString()).isEqualTo("order-service");
        assertThat(result.at("/entries/0/value").asDouble()).isEqualTo(100.0);
        assertThat(result.at("/entries/1/value").asDouble()).isEqualTo(25.0);
        assertThat(result.at("/entries/1/daysReportedZero").asInt()).isEqualTo(5);
        assertThat(result.at("/query/stage").asString()).isEqualTo("DEV");
    }

    @Test
    void getReactionFrequencies_rejectsInvalidCalls() {
        try (McpTestClient client = connect(tokens.withRoles())) {
            McpTestClient.ToolResult result = client.call(ReactionCountMcpTools.GET_REACTION_FREQUENCIES,
                    Map.of("stage", "DEV", "from", today.minusDays(40).toString(), "to", today.toString(),
                            "aggregation", "SUM"));
            assertThat(result.errorCode()).isEqualTo("WINDOW_NOT_AVAILABLE");
            // A required parameter that is missing is rejected by the schema validation of the MCP server
            McpTestClient.ToolResult missing = client.call(ReactionCountMcpTools.GET_REACTION_FREQUENCIES,
                    Map.of("stage", "DEV", "from", today.minusDays(1).toString(), "to", today.minusDays(1).toString()));
            assertThat(missing.isError()).isTrue();
            assertThat(missing.text()).contains("aggregation");
            assertThat(client.call(ReactionCountMcpTools.GET_REACTION_FREQUENCIES, Map.of("stage", "DEV",
                    "from", today.minusDays(1).toString(), "to", today.minusDays(1).toString(),
                    "aggregation", "AVERAGE")).errorCode()).isEqualTo("INVALID_PARAMETER");
        }
    }

    @Test
    void getRecentCounts() {
        JsonNode result = call(ReactionCountMcpTools.GET_RECENT_COUNTS, Map.of("stage", "dev",
                // from the seeded count: with the housekeeping off, the oldest stored day is complete
                "from", rawCountStart.toOffsetDateTime().toString(),
                "component", "order-service", "bucket", "1h"));

        assertThat(result.at("/entries/0/key").asString()).isEqualTo("R" + ORDER_REACTION);
        assertThat(result.at("/entries/0/total").asLong()).isEqualTo(3);
        assertThat(result.at("/entries/0/buckets/0/reports").asLong()).isEqualTo(1);
    }

    @Test
    void findChanges() {
        JsonNode result = call(ReactionCountMcpTools.FIND_CHANGES, Map.of("stage", "dev",
                "since", today.minusDays(5).toString()));

        assertThat(result.at("/total").asInt()).isEqualTo(1);
        assertThat(result.at("/changes/0/kind").asString()).isEqualTo("STOPPED");
        assertThat(result.at("/changes/0/reaction/id").asString()).isEqualTo("R" + BILLING_REACTION);
        assertThat(result.at("/changes/0/componentStillReporting").asBoolean()).isTrue();
        assertThat(result.at("/changes/0/medianBefore").asDouble()).isEqualTo(5.0);
    }

    private JsonNode call(String tool, Map<String, Object> arguments) {
        try (McpTestClient client = connect(tokens.withRoles())) {
            McpTestClient.ToolResult result = client.call(tool, arguments);
            assertThat(result.isError()).as(result.text()).isFalse();
            return json.readTree(result.text());
        }
    }

    private static List<String> names(JsonNode array, String field) {
        List<String> names = new ArrayList<>();
        array.forEach(node -> {
            JsonNode value = field == null ? node : node.get(field);
            names.add(value.isObject() ? value.get("id").asString() : value.asString());
        });
        return names;
    }

    private void reaction(long id, String component, String system, long trigger, OffsetDateTime identifiedAt) {
        jdbc.update("INSERT INTO reaction (id, component, reaction_id, system, interface_id, identified_at) "
                + "VALUES (?, ?, ?, ?, ?, ?)", id, component, "reaction-" + id, system, trigger, identifiedAt);
    }

    private void aggregated(long reaction, String component, LocalDate day, int count) {
        jdbc.update("INSERT INTO observed_reactions_aggregated (reaction_fk, component, date, count, "
                + "reaction_model_version) VALUES (?, ?, ?, ?, ?)", reaction, component, day, count,
                count > 0 ? 1 : null);
    }
}
