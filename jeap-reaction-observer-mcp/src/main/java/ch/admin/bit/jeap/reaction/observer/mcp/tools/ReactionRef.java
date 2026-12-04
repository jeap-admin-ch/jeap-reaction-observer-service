package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Reaction;

import java.time.LocalDate;

/**
 * A reaction: what a component does in response to its trigger.
 *
 * @param median               median of the daily counts within the statistics window, also those of zero
 * @param status               ACTIVE or SUPERSEDED (presumably replaced after a change of the reaction model version)
 * @param lastObserved         the last day with a count above zero within the window, or null
 * @param reactionModelVersion the reaction model version of that day, for presentation
 */
public record ReactionRef(String id, String component, String system, Integer median, String status,
                          LocalDate lastObserved, Integer reactionModelVersion) {

    static ReactionRef of(Reaction reaction) {
        return new ReactionRef(Ids.reaction(reaction.id()), reaction.component(), reaction.system(),
                reaction.median(), reaction.status().name(), reaction.lastObserved(), reaction.reactionModelVersion());
    }

    /** A reaction known from its counts only, e.g. one the graph does not hold yet. */
    static ReactionRef known(long id, String component, String system) {
        return new ReactionRef(Ids.reaction(id), component, system, null, null, null, null);
    }
}
