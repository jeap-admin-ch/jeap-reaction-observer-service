package ch.admin.bit.jeap.reaction.observer.kafka;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfigurationImportFilter;
import org.springframework.boot.autoconfigure.AutoConfigurationMetadata;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Switches the whole Kafka stack off when the Kafka input is disabled with
 * {@value #ENABLED_PROPERTY}{@code =false}, so that an instance with this module on its classpath runs with the HTTP
 * input only: without a broker, a schema registry and their configuration.
 * <p>
 * jEAP Messaging has no switch of its own: it registers its auto-configurations - the Kafka beans, the consumer
 * error handling, the contract check, the schema registry clients, the Kafka health indicator and more - whenever it
 * is on the classpath. They are filtered out by their package, together with those of Spring Boot for Kafka, so that
 * one added in a later version is filtered out as well. The listeners of this module are switched off by the
 * condition on {@link KafkaAutoConfiguration}.
 */
@Slf4j
public class KafkaInputAutoConfigurationFilter implements AutoConfigurationImportFilter, EnvironmentAware {

    static final String ENABLED_PROPERTY = "jeap.reaction.observer.service.kafka.enabled";

    /** The packages of the auto-configurations that start Kafka clients or need their configuration. */
    static final List<String> KAFKA_PACKAGES = List.of(
            "ch.admin.bit.jeap.messaging.",
            "org.springframework.boot.kafka.");

    private static final AtomicBoolean LOGGED = new AtomicBoolean();

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public boolean[] match(String[] autoConfigurationClasses, AutoConfigurationMetadata autoConfigurationMetadata) {
        boolean enabled = environment == null
                          || environment.getProperty(ENABLED_PROPERTY, Boolean.class, Boolean.TRUE);
        boolean[] matches = new boolean[autoConfigurationClasses.length];
        for (int i = 0; i < autoConfigurationClasses.length; i++) {
            matches[i] = enabled || !isKafka(autoConfigurationClasses[i]);
        }
        if (!enabled && LOGGED.compareAndSet(false, true)) {
            log.info("The Kafka input is disabled ({}=false): jEAP Messaging and Kafka are not started, the service " +
                     "takes reports over HTTP only.", ENABLED_PROPERTY);
        }
        return matches;
    }

    static boolean isKafka(String autoConfigurationClass) {
        return autoConfigurationClass != null && KAFKA_PACKAGES.stream().anyMatch(autoConfigurationClass::startsWith);
    }
}
