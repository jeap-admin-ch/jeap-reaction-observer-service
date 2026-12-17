package ch.admin.bit.jeap.reaction.observer.mcp;

import ch.admin.bit.jeap.reaction.observer.mcp.tools.McpStage;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.ReactionCountMcpTools;
import ch.admin.bit.jeap.reaction.observer.mcp.tools.ReactionGraphMcpTools;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Contributes the MCP server defaults of the reaction observer with the lowest precedence, so an instance can still
 * override each of them. This is done as an environment post processor rather than a {@code @PropertySource}
 * because Spring AI selects its transport auto-configuration by a condition on
 * {@code spring.ai.mcp.server.protocol}, which is evaluated before a {@code @PropertySource} would be loaded.
 */
public class ReactionObserverMcpEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String PROPERTY_SOURCE_NAME = "reactionObserverMcpDefaults";

    static final String SERVER_NAME = "reaction-observer";

    private static final String INSTRUCTIONS = """
            Reaction Observer of the stage %s: this server answers for this one \
            stage only, every result names it in source.stage, and each stage has a server of its own. It tells \
            which reactions the components (microservices) of the stage execute - a reaction is \
            what a component does in response to a trigger (an event, a command, an HTTP request or another \
            interface): the events and commands it emits and the HTTP operations it calls, its actions - and how \
            often. The graph covers the reactions observed within the statistics window (usually the last 30 days). \
            Start with get_observer_status for the window and how fresh the data is. Use \
            get_reaction_graph for the reactions of a system, a component or an interface, find_interfaces to find \
            an interface by name, find_causes to walk upstream (what leads to a reaction or an interface) and \
            find_reactions to walk downstream (what follows from it). For counts, get_reaction_frequencies reads the \
            daily counts of an explicit window of whole days, get_recent_counts the raw counts of today, and \
            find_changes lists reactions that stopped, are new, came back or were replaced since a given day. \
            System and component names are those of the architecture repository: pass its system and component \
            names, not aliases. Reaction ids (R...) and interface ids (I...) are ids of this stage only. The graph \
            connects reactions through the interfaces they share; it shows structure, not single executions.""";

    /**
     * Last among the post processors, after the configuration data (files, imports) is loaded, so that the stage
     * named in the instructions is known.
     */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    /** Fails the startup if the stage is not known by now: the server instructions name it. */
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        McpStage.verify(environment);
        if (!environment.getPropertySources().contains(PROPERTY_SOURCE_NAME)) {
            environment.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE_NAME,
                    defaults(environment.getProperty(McpStage.PROPERTY))));
        }
    }

    static Map<String, Object> defaults(String stage) {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("spring.ai.mcp.server.name", SERVER_NAME);
        String version = ReactionObserverMcpEnvironmentPostProcessor.class.getPackage().getImplementationVersion();
        if (version != null) {
            defaults.put("spring.ai.mcp.server.version", version);
        }
        // Names the stage as source.stage does
        defaults.put("spring.ai.mcp.server.instructions",
                INSTRUCTIONS.formatted(stage.strip().toUpperCase(Locale.ROOT)));
        // The jEAP MCP starter only supports a SYNC, STATELESS server
        defaults.put("spring.ai.mcp.server.type", "SYNC");
        defaults.put("spring.ai.mcp.server.protocol", "STATELESS");
        defaults.put("spring.ai.mcp.server.stateless.mcp-endpoint", "/mcp");
        defaults.put("spring.ai.mcp.server.annotation-scanner.enabled", "true");
        // Open to every caller: requests without a token reach the endpoint, and every tool permits every caller
        // (McpToolAccess). The REST API keeps requiring its role.
        defaults.put("jeap.mcp.security.anonymous-access", "true");
        // Only tools are offered
        defaults.put("spring.ai.mcp.server.capabilities.resource", "false");
        defaults.put("spring.ai.mcp.server.capabilities.prompt", "false");
        defaults.put("spring.ai.mcp.server.capabilities.completion", "false");
        // The graph tools read the graph held in memory
        for (String tool : List.of(ReactionGraphMcpTools.GET_REACTION_GRAPH, ReactionGraphMcpTools.FIND_INTERFACES,
                ReactionGraphMcpTools.FIND_CAUSES, ReactionGraphMcpTools.FIND_REACTIONS)) {
            defaults.put("jeap.mcp.tools." + tool + ".timeout", "5s");
        }
        defaults.put("jeap.mcp.tools." + ReactionGraphMcpTools.GET_OBSERVER_STATUS + ".timeout", "10s");
        defaults.put("jeap.mcp.limits.max-concurrent-calls", "8");
        // Each call of these four tools holds a database connection: at most 8 together, of the connection pool
        // (30 by default) shared with the Kafka listeners, the HTTP input of reports, the REST API and the scheduled
        // jobs
        for (String tool : List.of(ReactionGraphMcpTools.GET_OBSERVER_STATUS,
                ReactionCountMcpTools.GET_REACTION_FREQUENCIES, ReactionCountMcpTools.GET_RECENT_COUNTS,
                ReactionCountMcpTools.FIND_CHANGES)) {
            defaults.put("jeap.mcp.tools." + tool + ".max-concurrent-calls", "2");
        }
        for (String tool : List.of(ReactionCountMcpTools.GET_REACTION_FREQUENCIES,
                ReactionCountMcpTools.GET_RECENT_COUNTS, ReactionCountMcpTools.FIND_CHANGES)) {
            defaults.put("jeap.mcp.tools." + tool + ".timeout", "10s");
        }
        // Below the timeouts of the tools that query the counts, so that the database cancels a slow query before the
        // starter gives up on the call. The graph tools only look up a system or component name in the database.
        defaults.put("jeap.reaction.observer.mcp.query-timeout-seconds", "8");
        return defaults;
    }
}
