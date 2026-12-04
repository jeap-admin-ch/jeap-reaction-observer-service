package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.mcp.McpToolException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * The stage this instance observes. One instance of the service runs per stage, so its MCP server answers for that
 * one stage only, and the count tools take the stage as an explicit parameter that has to name it.
 */
@Component
public class McpStage {

    public static final String PROPERTY = "jeap.reaction.observer.mcp.stage";

    private final String name;

    McpStage(@Value("${" + PROPERTY + "}") String name) {
        this.name = name.strip().toUpperCase(Locale.ROOT);
    }

    /** Fails the startup without a stage, instead of every count tool call. */
    public static void verify(Environment environment) {
        if (!StringUtils.hasText(environment.getProperty(PROPERTY))) {
            throw new IllegalStateException("jeap-reaction-observer-mcp needs " + PROPERTY
                    + " to be set to the stage this instance observes, e.g. PROD.");
        }
    }

    public String name() {
        return name;
    }

    /** Fails a call about another stage, naming the stage this instance serves. */
    void check(String stage) {
        if (!name.equalsIgnoreCase(stage)) {
            throw new McpToolException(ToolErrorCodes.STAGE_NOT_SERVED,
                    "This server serves the stage %s, not %s. Use the reaction observer MCP server of %s."
                            .formatted(name, stage, stage));
        }
    }
}
