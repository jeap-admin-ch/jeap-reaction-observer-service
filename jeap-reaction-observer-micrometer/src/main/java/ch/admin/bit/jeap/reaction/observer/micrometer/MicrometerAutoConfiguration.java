package ch.admin.bit.jeap.reaction.observer.micrometer;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
class MicrometerAutoConfiguration {

    /** The metrics go to the registry of the application, which therefore has to have one. */
    @Bean
    @ConditionalOnMissingBean
    ReactionObserverMetrics reactionObserverMetrics(MeterRegistry meterRegistry) {
        return new MicrometerReactionObserverMetrics(meterRegistry);
    }
}
