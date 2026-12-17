package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;

@AutoConfiguration
@EnableTransactionManagement
@EnableJpaRepositories
@EntityScan
class PersistenceAutoConfiguration {

    @Bean
    public LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(dataSource);
    }

    @Bean
    ReactionRepositoryImpl identifiedReactionRepository(JpaReactionRepository jpaReactionRepository,
                                                        JpaActionRepository jpaActionRepository,
                                                        JpaObservationPropertiesRepository propertiesRepository,
                                                        JpaInterfaceRepository jpaInterfaceRepository,
                                                        JdbcTemplate jdbcTemplate) {
        return new ReactionRepositoryImpl(jpaReactionRepository, jpaActionRepository, propertiesRepository,
                jpaInterfaceRepository, new ReactionInserter(jdbcTemplate));
    }

    @Bean
    ObservedReactionRepositoryImpl observedReactionRepository(JpaObservedReactionRepository jpaObservedReactionRepository, JpaReactionRepository jpaReactionRepository, ReactionObserverMetrics reactionObserverMetrics) {
        return new ObservedReactionRepositoryImpl(jpaObservedReactionRepository, jpaReactionRepository, reactionObserverMetrics);
    }

    @Bean
    ReactionReportRepositoryImpl reactionReportRepository(JdbcTemplate jdbcTemplate) {
        return new ReactionReportRepositoryImpl(jdbcTemplate);
    }

    @Bean
    ObservedReactionsAggregatedRepositoryImpl observedReactionsAggregatedRepository(JdbcTemplate jdbcTemplate) {
        return new ObservedReactionsAggregatedRepositoryImpl(jdbcTemplate);
    }

    @Bean
    SystemRepositoryImpl systemRepository(JdbcTemplate jdbcTemplate) {
        return new SystemRepositoryImpl(jdbcTemplate);
    }

    @Bean
    ComponentRepositoryImpl componentRepository(JdbcTemplate jdbcTemplate) {
        return new ComponentRepositoryImpl(jdbcTemplate);
    }

    @Bean
    ReactionFrequencyRepositoryImpl reactionFrequencyRepository(JdbcTemplate jdbcTemplate) {
        return new ReactionFrequencyRepositoryImpl(jdbcTemplate);
    }
}
