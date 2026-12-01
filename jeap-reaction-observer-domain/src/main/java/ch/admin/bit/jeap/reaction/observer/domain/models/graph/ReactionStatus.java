package ch.admin.bit.jeap.reaction.observer.domain.models.graph;

/**
 * Whether a reaction is presumably superseded by a reaction that shows the same behaviour as a later reaction model
 * version observes it - see {@link Predecessor}.
 */
public enum ReactionStatus {
    ACTIVE,
    /**
     * Presumably superseded: a successor of the reaction was last observed on a later day than the reaction itself.
     * A presumption from structure, reaction model versions and days of observation, not a proof that the reaction
     * no longer occurs.
     */
    SUPERSEDED
}
