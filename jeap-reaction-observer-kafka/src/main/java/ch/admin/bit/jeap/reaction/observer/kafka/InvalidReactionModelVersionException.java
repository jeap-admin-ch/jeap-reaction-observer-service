package ch.admin.bit.jeap.reaction.observer.kafka;

import ch.admin.bit.jeap.messaging.avro.AvroMessage;
import ch.admin.bit.jeap.messaging.avro.errorevent.MessageHandlerException;
import ch.admin.bit.jeap.reaction.observer.domain.lineage.ObservationTypeCatalog;

/**
 * An event reports a reaction model version that does not exist: the first one is
 * {@value ObservationTypeCatalog#FIRST_MODEL_VERSION}. Such an event is rejected instead of stored, as the reaction
 * model version of a count is taken as evidence for what its emitter observed.
 * <p>
 * The error is permanent for the error handling: processing the event again does not help, its emitter has to be
 * corrected.
 */
class InvalidReactionModelVersionException extends MessageHandlerException {

    static final String ERROR_CODE = "INVALID_REACTION_MODEL_VERSION";

    private static final String DESCRIPTION = "The event reports a reaction model version that does not exist: the "
            + "first reaction model version is " + ObservationTypeCatalog.FIRST_MODEL_VERSION + ". The event is not "
            + "stored. Processing it again does not help: the emitter of the event has to be corrected.";

    private InvalidReactionModelVersionException(int reactionModelVersion, AvroMessage event) {
        super(Temporality.PERMANENT, null,
                "Reaction model version %d in the %s %s of %s".formatted(reactionModelVersion,
                        event.getType().getName(), event.getIdentity().getId(), event.getPublisher().getService()),
                ERROR_CODE, DESCRIPTION);
    }

    /**
     * @param reactionModelVersion the reaction model version the event reports
     * @throws InvalidReactionModelVersionException if there is no such reaction model version
     */
    static void throwIfInvalid(int reactionModelVersion, AvroMessage event) {
        if (reactionModelVersion < ObservationTypeCatalog.FIRST_MODEL_VERSION) {
            throw new InvalidReactionModelVersionException(reactionModelVersion, event);
        }
    }
}
