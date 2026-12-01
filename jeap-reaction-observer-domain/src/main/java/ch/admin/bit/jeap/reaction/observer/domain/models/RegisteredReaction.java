package ch.admin.bit.jeap.reaction.observer.domain.models;

import java.util.List;

/**
 * A reaction that has been registered with the observer, with what the graph is built from: its trigger and its
 * actions, each with the interface it refers to. An identified {@link Reaction} becomes a registered one when the
 * observer stores it: the reaction then has an id, and so has each of its interfaces.
 *
 * @param id                           the id the observer gave the reaction, which is the id of its node in the graph
 * @param lastIdentifiedByModelVersion the reaction model version of the emitter that identified the reaction last
 * @param trigger                      the trigger, or null for a reaction without one
 * @param actions                      the actions as they were registered
 */
public record RegisteredReaction(long id, String system, String component, int lastIdentifiedByModelVersion,
                                 RegisteredObservation trigger, List<RegisteredObservation> actions) {

    public RegisteredReaction {
        actions = List.copyOf(actions);
    }

    public boolean hasTrigger() {
        return trigger != null;
    }
}
