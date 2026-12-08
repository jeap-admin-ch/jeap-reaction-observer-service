package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PersistenceAutoConfiguration.class)
@MockitoBean(types = ReactionObserverMetrics.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TopicIdentityCleanupMigrationTest extends PostgresTestContainerBase {
    @Autowired
    private DataSource dataSource;

    @Test
    void removesOnlyUnreferencedLegacyMessagesAndKeepsStateForRollingDeployment() throws Exception {
        String schema = "topic_cleanup_test";
        Flyway activation = Flyway.configure().dataSource(dataSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.12.0").load();
        Flyway cleanup = Flyway.configure().dataSource(dataSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.13.0").cleanDisabled(false).load();
        try {
            activation.migrate();
            try (var connection = dataSource.getConnection()) {
                try {
                    connection.setSchema(schema);
                    var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
                    jdbc.execute("""
                            INSERT INTO interface (id, type, fqn) VALUES
                              (100, 'event', 'UnusedEvent'), (101, 'COMMAND', 'UnusedCommand'),
                              (102, 'event', 'ReferencedTrigger'), (103, 'command', 'ReferencedAction'),
                              (104, 'event', 'topic:ActiveEvent'), (105, 'command', ':UnknownTopicCommand'),
                              (106, 'http_request', 'GET/resource'), (107, 'custom', 'CustomInterface')
                            """);
                    jdbc.execute("INSERT INTO reaction (id, component, reaction_id, trigger_id, interface_id, identified_at) VALUES (1, 'a', 'r1', 't1', 102, now())");
                    jdbc.execute("INSERT INTO action (id, reaction_id, action_id, interface_id) VALUES (1, 1, 'a1', 103)");

                    cleanup.migrate();

                    assertThat(jdbc.queryForList("SELECT id FROM interface ORDER BY id", Long.class))
                            .containsExactly(102L, 103L, 104L, 105L, 106L, 107L);
                    assertThat(jdbc.queryForObject("SELECT interface_id FROM reaction WHERE id=1", Long.class)).isEqualTo(102L);
                    assertThat(jdbc.queryForObject("SELECT interface_id FROM action WHERE id=1", Long.class)).isEqualTo(103L);
                    assertThat(jdbc.queryForObject("SELECT enabled FROM topic_identity_state WHERE id=1 FOR SHARE", Boolean.class)).isTrue();
                    assertThat(cleanup.migrate().migrationsExecuted).isZero();
                } finally {
                    connection.setSchema("public");
                }
            }
        } finally {
            cleanup.clean();
        }
    }
}
