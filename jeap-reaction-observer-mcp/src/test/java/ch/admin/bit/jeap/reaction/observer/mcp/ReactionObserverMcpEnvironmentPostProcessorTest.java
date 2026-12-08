package ch.admin.bit.jeap.reaction.observer.mcp;

import ch.admin.bit.jeap.reaction.observer.mcp.tools.McpStage;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class ReactionObserverMcpEnvironmentPostProcessorTest {

    private static final String STAGE = McpStage.PROPERTY;

    private final ReactionObserverMcpEnvironmentPostProcessor postProcessor =
            new ReactionObserverMcpEnvironmentPostProcessor();

    @Test
    void contributesTheServerDefaults() {
        MockEnvironment environment = new MockEnvironment().withProperty(STAGE, "DEV");

        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("spring.ai.mcp.server.type")).isEqualTo("SYNC");
        assertThat(environment.getProperty("spring.ai.mcp.server.protocol")).isEqualTo("STATELESS");
        assertThat(environment.getProperty("spring.ai.mcp.server.stateless.mcp-endpoint")).isEqualTo("/mcp");
        assertThat(environment.getProperty("spring.ai.mcp.server.annotation-scanner.enabled")).isEqualTo("true");
        assertThat(environment.getProperty("spring.ai.mcp.server.name")).isEqualTo("reaction-observer");
        assertThat(environment.getProperty("spring.ai.mcp.server.instructions"))
                .contains("get_observer_status", "get_reaction_graph", "find_changes");
        assertThat(environment.getProperty("spring.ai.mcp.server.capabilities.resource")).isEqualTo("false");
        assertThat(environment.getProperty("spring.ai.mcp.server.capabilities.prompt")).isEqualTo("false");
        assertThat(environment.getProperty("spring.ai.mcp.server.capabilities.completion")).isEqualTo("false");
    }

    @Test
    void theInstructionsNameTheStage() {
        MockEnvironment environment = new MockEnvironment().withProperty(STAGE, " prod ");

        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("spring.ai.mcp.server.instructions"))
                .startsWith("Reaction Observer of the stage PROD: this server answers for this one stage only");
    }

    @Test
    void failsTheStartup_withoutAStageAtThisPoint() {
        MockEnvironment withoutStage = new MockEnvironment();
        MockEnvironment blankStage = new MockEnvironment().withProperty(STAGE, " ");

        assertThatIllegalStateException()
                .isThrownBy(() -> postProcessor.postProcessEnvironment(withoutStage, new SpringApplication()))
                .withMessageContaining(STAGE);
        assertThatIllegalStateException()
                .isThrownBy(() -> postProcessor.postProcessEnvironment(blankStage, new SpringApplication()));
    }

    @Test
    void runsAfterTheConfigurationDataIsLoaded() {
        assertThat(postProcessor.getOrder()).isEqualTo(Ordered.LOWEST_PRECEDENCE);
    }

    @Test
    void opensTheToolsToEveryCaller_untilAnInstanceRequiresAToken() {
        MockEnvironment open = new MockEnvironment().withProperty(STAGE, "DEV");
        MockEnvironment closed = new MockEnvironment().withProperty(STAGE, "DEV")
                .withProperty("jeap.mcp.security.anonymous-access", "false");

        postProcessor.postProcessEnvironment(open, new SpringApplication());
        postProcessor.postProcessEnvironment(closed, new SpringApplication());

        assertThat(open.getProperty("jeap.mcp.security.anonymous-access", Boolean.class)).isTrue();
        assertThat(closed.getProperty("jeap.mcp.security.anonymous-access", Boolean.class)).isFalse();
    }

    @Test
    void protectsTheConnectionPoolAndCancelsSlowQueries() {
        MockEnvironment environment = new MockEnvironment().withProperty(STAGE, "DEV");

        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("jeap.mcp.limits.max-concurrent-calls", Integer.class)).isEqualTo(8);
        assertThat(environment.getProperty("jeap.mcp.tools.find_changes.max-concurrent-calls", Integer.class))
                .isEqualTo(2);
        assertThat(environment.getProperty("jeap.mcp.tools.get_reaction_frequencies.timeout")).isEqualTo("10s");
        assertThat(environment.getProperty("jeap.mcp.tools.get_reaction_graph.timeout")).isEqualTo("5s");
        assertThat(environment.getProperty("jeap.reaction.observer.mcp.query-timeout-seconds", Integer.class))
                .as("below the timeout of the count tools").isEqualTo(8);
    }

    @Test
    void theInstanceConfigurationWins() {
        MockEnvironment environment = new MockEnvironment().withProperty(STAGE, "DEV")
                .withProperty("spring.ai.mcp.server.name", "reaction-observer-prod")
                .withProperty("jeap.mcp.tools.find_changes.timeout", "20s");

        postProcessor.postProcessEnvironment(environment, new SpringApplication());
        postProcessor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("spring.ai.mcp.server.name")).isEqualTo("reaction-observer-prod");
        assertThat(environment.getProperty("jeap.mcp.tools.find_changes.timeout")).isEqualTo("20s");
    }
}
