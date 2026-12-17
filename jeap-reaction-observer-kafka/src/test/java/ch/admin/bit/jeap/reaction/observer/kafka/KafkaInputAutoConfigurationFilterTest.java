package ch.admin.bit.jeap.reaction.observer.kafka;

import ch.admin.bit.jeap.reaction.observer.domain.ObservedReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurationImportFilter;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class KafkaInputAutoConfigurationFilterTest {

    private static final String[] AUTO_CONFIGURATIONS = {
            "ch.admin.bit.jeap.messaging.kafka.KafkaConfiguration",
            "ch.admin.bit.jeap.messaging.kafka.health.KafkaHealthConfiguration",
            "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
            "ch.admin.bit.jeap.reaction.observer.kafka.KafkaAutoConfiguration"};

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(KafkaAutoConfiguration.class))
            .withBean(ReactionRepository.class, () -> mock(ReactionRepository.class))
            .withBean(ObservedReactionRepository.class, () -> mock(ObservedReactionRepository.class));

    @Test
    void match_whenDisabled_thenFiltersTheAutoConfigurationsOfJeapMessagingAndSpringKafkaOnly() {
        boolean[] matches = filter(new MockEnvironment()
                .withProperty(KafkaInputAutoConfigurationFilter.ENABLED_PROPERTY, "false"))
                .match(AUTO_CONFIGURATIONS, null);

        assertThat(matches).containsExactly(false, false, false, true, true);
    }

    @Test
    void match_whenEnabled_thenKeepsAll() {
        boolean[] matches = filter(new MockEnvironment()
                .withProperty(KafkaInputAutoConfigurationFilter.ENABLED_PROPERTY, "true"))
                .match(AUTO_CONFIGURATIONS, null);

        assertThat(matches).containsOnly(true);
    }

    @Test
    void match_whenNotConfigured_thenKeepsAll() {
        boolean[] matches = filter(new MockEnvironment()).match(AUTO_CONFIGURATIONS, null);

        assertThat(matches).containsOnly(true);
    }

    @Test
    void filter_isRegisteredForSpringBoot() {
        assertThat(SpringFactoriesLoader.forDefaultResourceLocation().load(AutoConfigurationImportFilter.class))
                .hasAtLeastOneElementOfType(KafkaInputAutoConfigurationFilter.class);
    }

    @Test
    void autoConfiguration_whenNotConfigured_thenStartsTheListeners() {
        contextRunner
                .withPropertyValues(
                        "jeap.reaction.observer.service.kafka.reaction-identified-topic=identified",
                        "jeap.reaction.observer.service.kafka.reactions-observed-topic=observed")
                .run(context -> assertThat(context)
                        .hasSingleBean(ReactionIdentifiedEventListener.class)
                        .hasSingleBean(ReactionsObservedEventListener.class));
    }

    @Test
    void autoConfiguration_whenEnabledWithoutTopics_thenFailsAtStartup() {
        contextRunner
                .withPropertyValues(KafkaInputAutoConfigurationFilter.ENABLED_PROPERTY + "=true")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("reactionIdentifiedTopic"));
    }

    @Test
    void autoConfiguration_whenDisabled_thenNeedsNoTopicsAndStartsNoListener() {
        contextRunner
                .withPropertyValues(KafkaInputAutoConfigurationFilter.ENABLED_PROPERTY + "=false")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean(ReactionIdentifiedEventListener.class)
                        .doesNotHaveBean(ReactionsObservedEventListener.class)
                        .doesNotHaveBean(ReactionObserverKafkaProperties.class));
    }

    private static KafkaInputAutoConfigurationFilter filter(MockEnvironment environment) {
        KafkaInputAutoConfigurationFilter filter = new KafkaInputAutoConfigurationFilter();
        filter.setEnvironment(environment);
        return filter;
    }
}
