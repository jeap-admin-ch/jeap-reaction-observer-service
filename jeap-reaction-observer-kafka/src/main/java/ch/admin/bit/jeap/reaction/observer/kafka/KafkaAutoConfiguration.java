package ch.admin.bit.jeap.reaction.observer.kafka;

import ch.admin.bit.jeap.reaction.observer.domain.ObservedReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionRepository;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * The Kafka input: the listeners of the two reaction events. Active unless the Kafka input is disabled with
 * {@code jeap.reaction.observer.service.kafka.enabled=false}; then {@link KafkaInputAutoConfigurationFilter} keeps
 * jEAP Messaging and Kafka from starting as well, and the topics need not be configured.
 */
@AutoConfiguration
@ConditionalOnBooleanProperty(name = KafkaInputAutoConfigurationFilter.ENABLED_PROPERTY, matchIfMissing = true)
@EnableConfigurationProperties(ReactionObserverKafkaProperties.class)
public class KafkaAutoConfiguration {
    @Bean
    ReactionIdentifiedEventListener reactionIdentifiedEventListener(ReactionRepository repository) {
        return new ReactionIdentifiedEventListener(repository);
    }

    @Bean
    ReactionsObservedEventListener reactionsObservedEventListener(ObservedReactionRepository repository) {
        return new ReactionsObservedEventListener(repository);
    }
}
