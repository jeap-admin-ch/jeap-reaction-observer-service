package ch.admin.bit.jeap.reaction.observer.micrometer;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class MicrometerAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MicrometerAutoConfiguration.class));

    @Test
    void providesTheMetrics_onTheRegistryOfTheApplication() {
        contextRunner.withBean(MeterRegistry.class, SimpleMeterRegistry::new).run(context -> {
            assertThat(context).getBean(ReactionObserverMetrics.class)
                    .isInstanceOf(MicrometerReactionObserverMetrics.class);
            assertThat(context.getBean(MeterRegistry.class)
                    .find(MicrometerReactionObserverMetrics.UNKNOWN_REACTION_COUNTS).counter()).isNotNull();
        });
    }

    @Test
    void leavesTheMetricsToTheApplication_whereItBringsItsOwn() {
        ReactionObserverMetrics metricsOfTheApplication = mock(ReactionObserverMetrics.class);

        contextRunner.withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withBean(ReactionObserverMetrics.class, () -> metricsOfTheApplication)
                .run(context -> assertThat(context).getBean(ReactionObserverMetrics.class)
                        .isSameAs(metricsOfTheApplication));
    }

    @Test
    void failsToStart_withoutARegistry() {
        contextRunner.run(context -> assertThat(context).hasFailed());
    }
}
