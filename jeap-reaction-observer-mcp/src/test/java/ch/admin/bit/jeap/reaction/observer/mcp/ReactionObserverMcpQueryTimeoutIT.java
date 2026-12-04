package ch.admin.bit.jeap.reaction.observer.mcp;

import ch.admin.bit.jeap.mcp.test.McpTestClient;
import ch.admin.bit.jeap.mcp.test.McpTestTokens;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.ReactionCountMcpTools;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The query timeout of the tools ({@code jeap.reaction.observer.mcp.query-timeout-seconds}) makes the database cancel
 * a slow query itself: a call does not wait for the tool timeout of the MCP starter, and the query does not run on
 * after the call has failed, holding its connection. A query is made slow by a lock on the daily counts, which another
 * connection holds for the whole call.
 */
class ReactionObserverMcpQueryTimeoutIT extends McpIntegrationTestBase {

    private static final int PORT = TestSocketUtils.findAvailableTcpPort();
    private static final int QUERY_TIMEOUT_SECONDS = 1;
    // The tool timeout of the count tools set by the module
    private static final Duration TOOL_TIMEOUT = Duration.ofSeconds(5);

    @Autowired
    private McpTestTokens tokens;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void server(DynamicPropertyRegistry registry) {
        serveOn(registry, PORT);
        registry.add("jeap.reaction.observer.mcp.query-timeout-seconds", () -> QUERY_TIMEOUT_SECONDS);
    }

    @Test
    void aSlowQueryIsCancelledByTheDatabaseAtTheQueryTimeout() throws Exception {
        try (Connection lockHolder = dataSource.getConnection();
             McpTestClient client = connect(tokens.withRoles())) {
            lockHolder.setAutoCommit(false);
            try (Statement statement = lockHolder.createStatement()) {
                statement.execute("LOCK TABLE observed_reactions_aggregated IN ACCESS EXCLUSIVE MODE");
            }

            long started = System.nanoTime();
            McpTestClient.ToolResult result = client.call(ReactionCountMcpTools.GET_REACTION_FREQUENCIES,
                    Map.of("stage", "dev", "from", "2026-11-01", "to", "2026-11-30", "aggregation", "SUM"));
            Duration elapsed = Duration.ofNanos(System.nanoTime() - started);

            assertThat(result.errorCode()).isEqualTo("TIMEOUT");
            assertThat(elapsed).isGreaterThanOrEqualTo(Duration.ofSeconds(QUERY_TIMEOUT_SECONDS))
                    .isLessThan(TOOL_TIMEOUT);
            // the lock is still held, so a query that was not cancelled would still be waiting for it
            assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
                    + "AND datname = current_database()", Long.class)).isZero();
            lockHolder.rollback();
        }
    }
}
