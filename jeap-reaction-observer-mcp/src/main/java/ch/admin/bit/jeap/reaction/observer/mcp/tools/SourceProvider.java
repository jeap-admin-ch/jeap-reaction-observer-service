package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.CurrentReactionGraph;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.DayRange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * Creates the {@link Source} of the tool results.
 */
@Component
class SourceProvider {

    private final String name;
    private final McpStage stage;
    private final ToolClock clock;

    SourceProvider(@Value("${spring.ai.mcp.server.name}") String name, McpStage stage, ToolClock clock) {
        this.name = name;
        this.stage = stage;
        this.clock = clock;
    }

    Source of(CurrentReactionGraph graph) {
        return of(graph, null, null);
    }

    Source of(CurrentReactionGraph graph, DayRange aggregatedDays, OffsetDateTime rawCountsFrom) {
        return new Source(name, stage.name(), clock.zone().getId(), clock.at(clock.now()),
                clock.at(graph.refreshedAt()), graph.windowFrom(), aggregatedDays, rawCountsFrom);
    }
}
