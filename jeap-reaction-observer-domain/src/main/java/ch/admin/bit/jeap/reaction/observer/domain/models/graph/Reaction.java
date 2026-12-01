package ch.admin.bit.jeap.reaction.observer.domain.models.graph;

import lombok.Builder;

import java.time.LocalDate;
import java.util.Objects;

/**
 * This node representing a reaction in the graph.
 * Identified by a reaction ID and associated component.
 * Reactions are triggered by messages over a TriggerEdge.
 *
 * @param median               the median of the daily observation counts within the statistics window, or null
 *                             when none were aggregated. It is counted per reaction, which is why it is here and
 *                             not only on the trigger edge: a reaction that no message triggered has no edge to
 *                             carry it.
 * @param lastObserved         the latest day within the statistics window the reaction was counted on with a count
 *                             greater than zero, or null when there is no such day
 * @param reactionModelVersion the reaction model version of the day {@code lastObserved}, or the one of the last
 *                             identification of the reaction when that day has none. For presentation only
 * @param status               whether the reaction is presumably superseded
 */
@Builder
public record Reaction(
        long id,
        String component,
        String system,
        Integer median,
        LocalDate lastObserved,
        int reactionModelVersion,
        ReactionStatus status
) implements Node {

    public Reaction {
        Objects.requireNonNull(status, "status");
    }

    /** A reaction is built as active and observed by reaction model version 1 unless told otherwise. */
    public static ReactionBuilder builder() {
        return new ReactionBuilder().reactionModelVersion(1).status(ReactionStatus.ACTIVE);
    }
}
