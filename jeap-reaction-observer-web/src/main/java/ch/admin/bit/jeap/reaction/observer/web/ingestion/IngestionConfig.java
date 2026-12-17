package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.domain.ObservedReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionRepository;
import ch.admin.bit.jeap.security.resource.semanticAuthentication.ServletSemanticAuthorization;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** The input of reaction reports over HTTP. */
@Configuration
@EnableConfigurationProperties(IngestionProperties.class)
public class IngestionConfig {

    /** The path of the input, without the context path of the service. */
    public static final String REACTION_REPORTS_PATH = "/api/ingestion/v1/reaction-reports";

    @Bean
    ReactionReportValidator reactionReportValidator() {
        return new ReactionReportValidator(Clock.systemUTC());
    }

    @Bean
    ReactionReportStore reactionReportStore(ReactionRepository reactionRepository,
                                            ObservedReactionRepository observedReactionRepository) {
        return new ReactionReportStore(reactionRepository, observedReactionRepository);
    }

    /**
     * Registered for the input only, and after the security filter chain: the filter needs the authenticated token.
     * Not a bean of its own, which Spring Boot would register for every request.
     */
    @Bean
    FilterRegistrationBean<ReactionReportAdmissionFilter> reactionReportAdmissionFilter(
            ServletSemanticAuthorization authorization, IngestionProperties properties) {
        FilterRegistrationBean<ReactionReportAdmissionFilter> registration =
                new FilterRegistrationBean<>(new ReactionReportAdmissionFilter(authorization, properties));
        registration.addUrlPatterns(REACTION_REPORTS_PATH);
        registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER + 10);
        return registration;
    }
}
