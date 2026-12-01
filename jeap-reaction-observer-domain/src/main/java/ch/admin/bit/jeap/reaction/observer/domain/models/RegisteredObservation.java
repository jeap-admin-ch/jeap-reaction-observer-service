package ch.admin.bit.jeap.reaction.observer.domain.models;

/**
 * A trigger or an action of a {@link RegisteredReaction}: the id of the observation as the emitter computed it, and
 * the interface it refers to.
 * <p>
 * Two observations are the same if they have the same observation id <b>and</b> the same interface, which is what
 * the equality of this record says. The observation id alone is not enough - the emitter replaces characters in it,
 * so that two interfaces can share one id - and neither is the interface, as only the id carries what else the
 * emitter observed, e.g. the topic of a message.
 *
 * @param observationId     the id of the observation, compared as a whole and never taken apart
 * @param observedInterface the interface the observation was made on
 */
public record RegisteredObservation(String observationId, RegisteredInterface observedInterface) {

    /** The observation type of the interface, e.g. {@code event} or {@code http_request}. */
    public String interfaceType() {
        return observedInterface.type();
    }
}
