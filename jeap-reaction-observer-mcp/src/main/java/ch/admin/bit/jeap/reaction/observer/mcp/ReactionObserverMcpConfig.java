package ch.admin.bit.jeap.reaction.observer.mcp;

import ch.admin.bit.jeap.reaction.observer.mcp.tools.McpStage;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.core.env.Environment;

/**
 * Publishes the reaction observer tools on the MCP endpoint of the jEAP MCP starter. Active as soon as this module is
 * on the classpath; the server defaults are contributed by {@link ReactionObserverMcpEnvironmentPostProcessor}.
 */
@AutoConfiguration
@ComponentScan
class ReactionObserverMcpConfig {

    ReactionObserverMcpConfig(Environment environment) {
        McpStage.verify(environment);
    }
}
