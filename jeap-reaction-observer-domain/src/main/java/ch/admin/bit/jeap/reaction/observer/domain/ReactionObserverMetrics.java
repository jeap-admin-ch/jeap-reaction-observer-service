package ch.admin.bit.jeap.reaction.observer.domain;

/**
 * What the observer counts of what it accepts without being able to use it fully. The service needs one
 * implementation of it; the one for Micrometer is in the module {@code jeap-reaction-observer-micrometer}.
 */
public interface ReactionObserverMetrics {

    /** Counts observed reaction counts that were skipped because their reaction id is not known. */
    void unknownReactionCountsSkipped(int skipped);

    /**
     * Counts an interface of a known observation type whose FQN could not be parsed.
     *
     * @param type the observation type, one of {@link InterfaceNodeFactory#PARSED_TYPES} in any case
     */
    void unparsableInterface(String type);
}
