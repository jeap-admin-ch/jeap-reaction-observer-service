package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PersistenceAutoConfiguration.class)
@MockitoBean(types = ReactionObserverMetrics.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MessageTopicMigrationTest extends PostgresTestContainerBase {
    @Autowired
    private DataSource dataSource;

    @Test
    void preparesSchemaWithoutChangingExistingAssignmentsOrCounts() throws Exception {
        String schema = "topic_migration_test";
        Flyway old = Flyway.configure().dataSource(dataSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.8.0").load();
        Flyway latest = Flyway.configure().dataSource(dataSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.11.0")
                .cleanDisabled(false).load();
        try {
            old.migrate();
            try (var connection = dataSource.getConnection()) {
                try {
                    connection.setSchema(schema);
                    var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
                    jdbc.execute("INSERT INTO interface (id, type, fqn) VALUES (100, 'event', 'Shared/variant'), (200, 'http_request', 'service GET /')");
                    jdbc.execute("""
                            INSERT INTO reaction (id, component, reaction_id, trigger_id, interface_id, identified_at)
                            VALUES (1, 'a', 'r1', 't1', 100, now()), (2, 'b', 'r2', 't2', 100, now()),
                                   (3, 'legacy', 'r3', 't3', 100, now()), (4, 'http', 'r4', 't4', 200, now())
                            """);
                    jdbc.execute("INSERT INTO action (id, reaction_id, action_id, interface_id) VALUES (1, 1, 'a1', 100), (2, 2, 'a2', 100)");
                    jdbc.execute("""
                            INSERT INTO observation_property (id, reaction_trigger_fk, action_fk, property_key, property_value)
                            VALUES (1, 1, null, 'topic', 'topic-a'), (2, 2, null, 'topic', 'topic-b'),
                                   (3, null, 1, 'topic', 'topic-b'), (4, null, 2, 'topic', 'topic-a'),
                                   (5, 4, null, 'topic', 'ignored')
                            """);
                    jdbc.execute("""
                            INSERT INTO observed_reaction (id, reaction_fk, idempotence_id, timeframe_start, timeframe_end, observation_date, count)
                            VALUES (1, 1, 'count1', now(), now(), current_date, 7)
                            """);
                    jdbc.execute("INSERT INTO observed_reactions_aggregated (reaction_fk, component, date, count) VALUES (1, 'a', current_date, 7)");
                    latest.migrate();
                    assertThat(jdbc.queryForObject("""
                            SELECT character_maximum_length FROM information_schema.columns
                            WHERE table_schema = ? AND table_name = 'interface' AND column_name = 'fqn'
                            """, Integer.class, schema)).isNull();
                    // The preparation schema still accepts the original writer and its unique lookup.
                    jdbc.execute("INSERT INTO interface (id, type, fqn) VALUES (300, 'event', 'OldWriter') ON CONFLICT DO NOTHING");
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM interface WHERE type='event' AND fqn='Shared/variant'", Integer.class)).isEqualTo(1);
                    assertThat(jdbc.queryForObject("SELECT enabled FROM topic_identity_state WHERE id=1", Boolean.class)).isFalse();
                    assertThat(jdbc.queryForList("SELECT interface_id FROM reaction ORDER BY id", Long.class))
                            .containsExactly(100L, 100L, 100L, 200L);
                    assertThat(jdbc.queryForObject("SELECT count FROM observed_reaction WHERE reaction_fk=1", Integer.class)).isEqualTo(7);
                    assertThat(jdbc.queryForObject("SELECT count FROM observed_reactions_aggregated WHERE reaction_fk=1", Integer.class)).isEqualTo(7);
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM observation_property", Integer.class)).isEqualTo(5);
                } finally {
                    if (!connection.getAutoCommit()) {
                        connection.rollback();
                        connection.setAutoCommit(true);
                    }
                    connection.setSchema("public");
                }
            }
        } finally {
            latest.clean();
        }
    }

}
