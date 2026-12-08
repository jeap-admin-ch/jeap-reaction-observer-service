package ch.admin.bit.jeap.reaction.observer.mcp;

import ch.admin.bit.jeap.mcp.config.McpProperties;
import ch.admin.bit.jeap.mcp.test.McpTestClient;
import ch.admin.bit.jeap.mcp.test.McpTestTokens;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.ReactionCountMcpTools;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.ReactionGraphMcpTools;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The MCP endpoint as the module configures it: open to every caller ({@code jeap.mcp.security.anonymous-access=true}).
 * A token that is present is still validated, and opening the MCP endpoint opens nothing else.
 */
class ReactionObserverMcpOpenAccessIT extends McpIntegrationTestBase {

    private static final int PORT = TestSocketUtils.findAvailableTcpPort();

    @Autowired
    private McpTestTokens tokens;
    @Autowired
    private McpProperties mcpProperties;

    @DynamicPropertySource
    static void server(DynamicPropertyRegistry registry) {
        serveOn(registry, PORT);
    }

    @Test
    void isTheDefaultOfTheModule() {
        assertThat(mcpProperties.getSecurity().isAnonymousAccess()).isTrue();
    }

    @Test
    void aCallerWithoutAToken_canListAndCallEveryTool() {
        McpSyncClient client = connectAnonymously();
        try {
            assertThat(client.listTools().tools()).extracting(McpSchema.Tool::name).containsExactlyInAnyOrder(
                    ReactionGraphMcpTools.GET_REACTION_GRAPH, ReactionGraphMcpTools.FIND_INTERFACES,
                    ReactionGraphMcpTools.FIND_CAUSES, ReactionGraphMcpTools.FIND_REACTIONS,
                    ReactionGraphMcpTools.GET_OBSERVER_STATUS, ReactionCountMcpTools.GET_REACTION_FREQUENCIES,
                    ReactionCountMcpTools.GET_RECENT_COUNTS, ReactionCountMcpTools.FIND_CHANGES);
            assertThat(client.getServerInstructions()).startsWith("Reaction Observer of the stage DEV:");
            assertThat(call(client, ReactionGraphMcpTools.GET_OBSERVER_STATUS, Map.of()).isError()).isFalse();
            // Reaching the tool is what counts here: an unknown name is a business error, not FORBIDDEN
            assertThat(call(client, ReactionGraphMcpTools.GET_REACTION_GRAPH, Map.of("system", "unknown"))
                    .errorCode()).isEqualTo("SYSTEM_NOT_FOUND");
            assertThat(call(client, ReactionCountMcpTools.FIND_CHANGES, Map.of("since", "2026-01-01"))
                    .errorCode()).isEqualTo("WINDOW_NOT_AVAILABLE");
        } finally {
            client.closeGracefully();
        }
    }

    @Test
    void aCallerWithAValidTokenWithoutARole_canCallTheTools() {
        try (McpTestClient client = connect(tokens.withRoles())) {
            assertThat(client.call(ReactionGraphMcpTools.GET_OBSERVER_STATUS).isError()).isFalse();
        }
    }

    @Test
    void aTokenThatIsPresent_isStillValidated() throws Exception {
        assertThat(postMcp(null).statusCode()).as("no token").isEqualTo(200);
        assertThat(postMcp("Bearer " + tokens.expired()).statusCode()).as("expired token").isEqualTo(401);
        assertThat(postMcp("Bearer " + tokens.fromUnknownIssuer()).statusCode()).as("unknown issuer")
                .isEqualTo(401);
    }

    @Test
    void openingTheMcpEndpoint_opensNothingElse() throws Exception {
        assertThat(get("/api/systems/names", null).statusCode()).as("REST API without token").isEqualTo(401);
        assertThat(get("/api/systems/names", "Bearer " + tokens.withRoles()).statusCode()).as("REST API without role")
                .isEqualTo(403);
    }

    private static McpTestClient.ToolResult call(McpSyncClient client, String tool, Map<String, Object> arguments) {
        return new McpTestClient.ToolResult(client.callTool(new McpSchema.CallToolRequest(tool, arguments)));
    }
}
