package ch.admin.bit.jeap.reaction.observer.domain.lineage;

import ch.admin.bit.jeap.reaction.observer.domain.models.ReactionStatistics;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredReaction;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

/**
 * Which reactions may be how an earlier reaction model version reported the behaviour of another reaction, and
 * which of them are presumably superseded.
 * <p>
 * When a component moves to a later reaction model version, the library sees the same behaviour in more detail,
 * and what it reports is a new reaction with a new id. Until the old reaction falls out of the statistics window,
 * the same behaviour is in the graph twice. The lineage connects the two.
 * <p>
 * <b>Predecessor.</b> For a reaction R' the service asks how an earlier model version would have reported the same
 * execution, by leaving out what that model version could not see (see {@link ObservationTypeCatalog}). A reaction
 * R of the same component is a predecessor of R' if it has exactly such a structure, and if every count of R within
 * the window is known to come from a model version that could not see more. R then is a possible earlier view of R'
 * by its structure. A reaction that a later model version counted with the structure of R is a variant of its own,
 * not an earlier view, and is no predecessor.
 * <p>
 * <b>Superseded.</b> A predecessor is presumably superseded once one of its successors was last observed on a
 * later day than the predecessor itself. Observed on the same day, both stay active: the daily counts do not say
 * which came first.
 * <p>
 * Derived from the stored reactions and their daily counts alone, without a parameter, and never stored: every
 * refresh of the graph derives it anew, so a corrected rule applies to the whole window.
 *
 * @param predecessorLinks      the edges from a successor to its predecessor, at most one per pair
 * @param supersededReactionIds the ids of the reactions that are presumably superseded
 */
public record Lineage(Set<PredecessorLink> predecessorLinks, Set<Long> supersededReactionIds) {

    /** A reaction and a reaction that may be its earlier view, by the ids of the stored reactions. */
    public record PredecessorLink(long successorId, long predecessorId) {
    }

    public Lineage {
        predecessorLinks = Set.copyOf(predecessorLinks);
        supersededReactionIds = Set.copyOf(supersededReactionIds);
    }

    /**
     * @param catalog    what each reaction model version observes
     * @param reactions  the reactions to connect
     * @param statistics the statistics of the reactions within the window, by the id of the reaction; a reaction
     *                   without statistics takes no part
     */
    public static Lineage derive(ObservationTypeCatalog catalog, Collection<RegisteredReaction> reactions,
                                 Map<Long, ReactionStatistics> statistics) {
        return new LineageDerivation(catalog, statistics).derive(reactions);
    }

    public boolean isSuperseded(long reactionId) {
        return supersededReactionIds.contains(reactionId);
    }
}
