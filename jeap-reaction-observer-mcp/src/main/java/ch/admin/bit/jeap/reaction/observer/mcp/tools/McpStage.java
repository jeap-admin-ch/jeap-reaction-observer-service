package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * The stage this instance observes. One instance of the service runs per stage, so its MCP server answers for that
 * one stage only: the server instructions and the source of every result name it, and no tool takes a stage.
 */
@Component
public class McpStage {

    public static final String PROPERTY = "jeap.reaction.observer.mcp.stage";

    private final String name;

    McpStage(@Value("${" + PROPERTY + "}") String name) {
        this.name = name.strip().toUpperCase(Locale.ROOT);
    }

    /** Fails the startup without a stage: the instructions and the source of every result need it. */
    public static void verify(Environment environment) {
        if (!StringUtils.hasText(environment.getProperty(PROPERTY))) {
            throw new IllegalStateException("jeap-reaction-observer-mcp needs " + PROPERTY
                    + " to be set to the stage this instance observes, e.g. PROD.");
        }
    }

    public String name() {
        return name;
    }
}
