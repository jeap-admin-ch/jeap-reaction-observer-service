package ch.admin.bit.jeap.reaction.observer.kafka;

import ch.admin.bit.jeap.reaction.observer.domain.models.ObservedReaction;
import ch.admin.bit.jeap.reaction.observer.domain.ObservedReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.models.Timeframe;
import ch.admin.bit.jeap.reaction.observer.event.observed.Observation;
import ch.admin.bit.jeap.reaction.observer.event.observed.ReactionsObservedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;

import java.util.List;

@Slf4j
class ReactionsObservedEventListener {

    private final ObservedReactionRepository observedReactionRepository;

    ReactionsObservedEventListener(ObservedReactionRepository observedReactionRepository) {
        this.observedReactionRepository = observedReactionRepository;
    }

    @KafkaListener(topics = "${jeap.reaction.observer.service.kafka.reactions-observed-topic}")
    public void onReactionsObservedEvent(ReactionsObservedEvent event, Acknowledgment ack) {
        List<ObservedReaction> observedReactions = toObservedReactions(event);
        log.debug("Observed reactions: {}", observedReactions);
        observedReactionRepository.saveAll(event.getIdentity().getIdempotenceId(), observedReactions);
        ack.acknowledge();
    }

    private List<ObservedReaction> toObservedReactions(ReactionsObservedEvent event) {
        InvalidReactionModelVersionException.throwIfInvalid(event.getPayload().getReactionModelVersion(), event);
        return event.getPayload().getObservations().stream()
                .map(observation -> toDomainObject(event, observation))
                .toList();
    }

    private ObservedReaction toDomainObject(ReactionsObservedEvent event, Observation observation) {
        var payload = event.getPayload();
        var timeframe = payload.getTimeframe();
        var component = event.getPublisher().getService();
        return new ObservedReaction(component, observation.getReactionId(),
                Timeframe.ofInstantsInDefaultTimezone(timeframe.getStart(), timeframe.getEnd()), observation.getCount(),
                payload.getReactionModelVersion(), observation.getMinUnidentifiedActions(),
                observation.getObservationsWithUnidentifiedActions(), observation.getUnidentifiedActions());
    }
}
