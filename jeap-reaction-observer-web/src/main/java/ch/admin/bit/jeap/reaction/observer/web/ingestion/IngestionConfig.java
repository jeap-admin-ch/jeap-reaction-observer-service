package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.domain.ObservedReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionReportRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionRepository;
import ch.admin.bit.jeap.reaction.observer.web.api.TraceIds;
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

    /**
     * The root of the ingestion API, without the context path of the service: an API of its own for the services that
     * report reactions, apart from the read API under {@code /api}.
     */
    public static final String INGESTION_API_PATH = "/ingestion-api";
    /** The collection of the reaction reports. */
    private static final String REACTION_REPORTS_PATH = INGESTION_API_PATH + "/reaction-reports";
    /** The path of one report, by its id. */
    public static final String REACTION_REPORT_PATH = REACTION_REPORTS_PATH + "/{reportId}";

    @Bean
    ReactionReportValidator reactionReportValidator() {
        return new ReactionReportValidator(Clock.systemUTC());
    }

    @Bean
    ReactionReportStore reactionReportStore(ReactionReportRepository reactionReportRepository,
                                            ReactionRepository reactionRepository,
                                            ObservedReactionRepository observedReactionRepository) {
        return new ReactionReportStore(reactionReportRepository, reactionRepository, observedReactionRepository);
    }

    /**
     * Registered for the input only, and after the security filter chain: the filter needs the authenticated token.
     * Not a bean of its own, which Spring Boot would register for every request.
     */
    @Bean
    FilterRegistrationBean<ReactionReportAdmissionFilter> reactionReportAdmissionFilter(
            ServletSemanticAuthorization authorization, IngestionProperties properties, TraceIds traceIds) {
        FilterRegistrationBean<ReactionReportAdmissionFilter> registration =
                new FilterRegistrationBean<>(new ReactionReportAdmissionFilter(authorization, properties, traceIds));
        // A servlet URL pattern: every path below the collection, i.e. every report
        registration.addUrlPatterns(REACTION_REPORTS_PATH + "/*");
        registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER + 10);
        return registration;
    }
}
