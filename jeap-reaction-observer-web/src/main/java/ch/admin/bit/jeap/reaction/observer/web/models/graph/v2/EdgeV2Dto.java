package ch.admin.bit.jeap.reaction.observer.web.models.graph.v2;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Action;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Predecessor;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Trigger;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An edge of a graph of the API v2: its type and the ids of its two nodes, nothing else. Which kind of node is at
 * which end follows from the type, and the median of a reaction is on its node. A {@code PREDECESSOR} edge carries
 * no reason either: there is one source of such edges, so the reason would always be the same.
 */
@Schema(description = "An edge of the graph, from the node sourceId to the node targetId")
public record EdgeV2Dto(
        @Schema(description = "Kind of edge. Known values: TRIGGER (interface to reaction), ACTION (reaction to "
                              + "interface), PREDECESSOR (reaction to a reaction that may be how an earlier reaction "
                              + "model version reported the same behaviour; only in a response that has both "
                              + "reactions). A PREDECESSOR edge always stands for this earlier view of a reaction "
                              + "model version: an edge between reactions for any other reason gets an edgeType of "
                              + "its own. Not a closed set: ignore an edge with an unknown value.",
                requiredMode = Schema.RequiredMode.REQUIRED, example = "TRIGGER")
        String edgeType,
        @Schema(description = "Id of the node the edge starts at", requiredMode = Schema.RequiredMode.REQUIRED,
                example = "I14")
        String sourceId,
        @Schema(description = "Id of the node the edge ends at", requiredMode = Schema.RequiredMode.REQUIRED,
                example = "R201")
        String targetId
) {

    public static final String TRIGGER = "TRIGGER";
    public static final String ACTION = "ACTION";
    /**
     * From a reaction to a reaction that may be its earlier view. Reserved for that for good: consumers label the
     * edge accordingly, so an edge between reactions for another reason needs a type of its own.
     */
    public static final String PREDECESSOR = "PREDECESSOR";

    public static EdgeV2Dto from(Trigger trigger) {
        return new EdgeV2Dto(TRIGGER, NodeV2Id.ofInterface(trigger.source().id()),
                NodeV2Id.ofReaction(trigger.target().id()));
    }

    public static EdgeV2Dto from(Action action) {
        return new EdgeV2Dto(ACTION, NodeV2Id.ofReaction(action.source().id()),
                NodeV2Id.ofInterface(action.target().id()));
    }

    public static EdgeV2Dto from(Predecessor predecessor) {
        return new EdgeV2Dto(PREDECESSOR, NodeV2Id.ofReaction(predecessor.source().id()),
                NodeV2Id.ofReaction(predecessor.target().id()));
    }
}
