package ch.admin.bit.jeap.reaction.observer.domain.models.graph;

import lombok.Builder;

/**
 * Edge from a reaction to a reaction that may be how an earlier reaction model version reported the same behaviour:
 * the target has a structure the earlier model version would have reported for the source, and was only counted by
 * such a model version within the statistics window.
 * <p>
 * A possible assignment by structure - not a proof that the two show the same execution, and not a statement that
 * the predecessor is outdated: that is what {@link ReactionStatus} is for.
 *
 * @param source the successor
 * @param target the predecessor
 */
@Builder
public record Predecessor(
        Reaction source,
        Reaction target
) implements Edge {
}
