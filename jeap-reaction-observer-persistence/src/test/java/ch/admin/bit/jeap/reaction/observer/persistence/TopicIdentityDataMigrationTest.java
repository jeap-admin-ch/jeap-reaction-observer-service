package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.MessageInterfaceFqn;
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
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PersistenceAutoConfiguration.class)
@MockitoBean(types = ReactionObserverMetrics.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TopicIdentityDataMigrationTest extends PostgresTestContainerBase {
    @Autowired
    private DataSource dataSource;

    @Test
    void migratesStoredTopicsWithoutLosingReactionsOrCounts() throws Exception {
        migrate(false);
    }

    @Test
    void rollsBackAllChangesAfterFailureAndCanRetry() throws Exception {
        migrate(true);
    }

    @Test
    void changesNothingWhenTopicIdentityIsAlreadyActive() throws Exception {
        String schema = "topic_migration_active_test";
        Flyway old = Flyway.configure().dataSource(dataSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.11.0").load();
        Flyway latest = Flyway.configure().dataSource(dataSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.12.0")
                .cleanDisabled(false).load();
        try {
            old.migrate();
            try (var connection = dataSource.getConnection()) {
                try {
                    connection.setSchema(schema);
                    var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
                    jdbc.execute("UPDATE topic_identity_state SET enabled = true WHERE id = 1");
                    jdbc.execute("INSERT INTO interface (id, type, fqn) VALUES (100, 'event', 't:Shared')");
                    jdbc.execute("INSERT INTO reaction (id, component, reaction_id, trigger_id, interface_id, identified_at) VALUES (1, 'a', 'r1', 't1', 100, now())");
                    jdbc.execute("INSERT INTO action (id, reaction_id, action_id, interface_id) VALUES (1, 1, 'a1', 100)");
                    jdbc.execute("INSERT INTO observation_property (id, reaction_trigger_fk, action_fk, property_key, property_value) VALUES (1, 1, null, 'topic', 't'), (2, null, 1, 'topic', 't')");

                    latest.migrate();

                    assertThat(jdbc.queryForList("SELECT fqn FROM interface", String.class)).containsExactly("t:Shared");
                    assertThat(jdbc.queryForObject("SELECT interface_id FROM reaction WHERE id = 1", Long.class)).isEqualTo(100L);
                    assertThat(jdbc.queryForObject("SELECT interface_id FROM action WHERE id = 1", Long.class)).isEqualTo(100L);
                } finally {
                    connection.setSchema("public");
                }
            }
        } finally {
            latest.clean();
        }
    }

    @Test
    void activationRunsBeforeNewShareLockers() throws Exception {
        String schema = "topic_migration_queue_test";
        DataSource testSource = dataSourceOfSchema(schema);
        Flyway preparation = Flyway.configure().dataSource(testSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.11.0").load();
        Flyway activation = Flyway.configure().dataSource(testSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.12.0")
                .initSql("SET statement_timeout = '20s'").cleanDisabled(false).load();
        try {
            preparation.migrate();
            try (var oldWriter = testSource.getConnection(); var newWriter = testSource.getConnection()) {
                oldWriter.setSchema(schema);
                newWriter.setSchema(schema);
                oldWriter.setAutoCommit(false);
                newWriter.setAutoCommit(false);
                var oldJdbc = new JdbcTemplate(new SingleConnectionDataSource(oldWriter, true));
                var newJdbc = new JdbcTemplate(new SingleConnectionDataSource(newWriter, true));
                var monitor = new JdbcTemplate(testSource);
                Long stateTable = monitor.queryForObject("SELECT ?::regclass::oid", Long.class, schema + ".topic_identity_state");
                String waitingLock = "SELECT count(*) FROM pg_locks WHERE relation = ? AND mode = ? AND NOT granted";
                try (var executor = Executors.newFixedThreadPool(2)) {
                    try {
                        assertThat(oldJdbc.queryForObject("SELECT enabled FROM topic_identity_state WHERE id=1 FOR SHARE", Boolean.class)).isFalse();
                        var migration = executor.submit(activation::migrate);
                        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                                assertThat(monitor.queryForObject(waitingLock, Integer.class,
                                        stateTable, "ExclusiveLock")).isEqualTo(1));

                        newJdbc.execute("SET LOCAL statement_timeout = '20s'");
                        var subsequentWrite = executor.submit(() -> newJdbc.queryForObject(
                                "SELECT enabled FROM topic_identity_state WHERE id=1 FOR SHARE", Boolean.class));
                        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                                assertThat(monitor.queryForObject(waitingLock, Integer.class,
                                        stateTable, "RowShareLock")).isEqualTo(1));

                        oldWriter.commit();
                        migration.get(20, TimeUnit.SECONDS);
                        assertThat(subsequentWrite.get(20, TimeUnit.SECONDS)).isTrue();
                    } finally {
                        // Release the initial blocker even if an assertion fails, before joining the workers.
                        oldWriter.rollback();
                    }
                } finally {
                    newWriter.rollback();
                    oldWriter.setSchema("public");
                    newWriter.setSchema("public");
                }
            }
        } finally {
            activation.clean();
        }
    }

    private void migrate(boolean failFirst) throws Exception {
        String schema = "topic_migration_test";
        Flyway old = Flyway.configure().dataSource(dataSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.11.0").load();
        Flyway latest = Flyway.configure().dataSource(dataSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.12.0")
                .cleanDisabled(false).load();
        try {
            old.migrate();
            try (var connection = dataSource.getConnection()) {
                try {
                    connection.setSchema(schema);
                    var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
                    jdbc.execute("INSERT INTO interface (id, type, fqn) VALUES (100, 'event', 'Shared/variant'), (200, 'http_request', 'service GET /'), (300, 'command', 'DoWork'), (400, 'EVENT', 'Loud')");
                    jdbc.execute("""
                            INSERT INTO reaction (id, component, reaction_id, trigger_id, interface_id, identified_at)
                            VALUES (1, 'a', 'r1', 't1', 100, now()), (2, 'b', 'r2', 't2', 100, now()),
                                   (3, 'legacy', 'r3', 't3', 100, now()), (4, 'http', 'r4', 't4', 200, now()),
                                   (5, 'command', 'r5', 't5', 300, now()), (6, 'empty', 'r6', 't6', 100, now()),
                                   (7, 'missing', 'r7', 't7', 100, now()), (8, 'upper', 'r8', 't8', 400, now())
                            """);
                    jdbc.execute("INSERT INTO action (id, reaction_id, action_id, interface_id) VALUES (1, 1, 'a1', 100), (2, 2, 'a2', 100), (3, 5, 'a3', 300), (4, 6, 'a4', 100), (5, 7, 'a5', 100)");
                    jdbc.execute("""
                            INSERT INTO observation_property (id, reaction_trigger_fk, action_fk, property_key, property_value)
                            VALUES (1, 1, null, 'topic', 'topic-a'), (2, 2, null, 'topic', 'topic-b'),
                                   (3, null, 1, 'topic', 'topic-b'), (4, null, 2, 'topic', 'topic-a'),
                                   (5, 4, null, 'topic', 'ignored'), (6, 5, null, 'topic', 'commands:in%'),
                                   (7, null, 3, 'topic', 'commands-out'), (8, 6, null, 'topic', ''),
                                   (9, null, 4, 'topic', ''), (10, 8, null, 'topic', 'loud')
                            """);
                    jdbc.execute("""
                            INSERT INTO observed_reaction (id, reaction_fk, idempotence_id, timeframe_start, timeframe_end, observation_date, count)
                            VALUES (1, 1, 'count1', now(), now(), current_date, 7)
                            """);
                    jdbc.execute("INSERT INTO observed_reactions_aggregated (reaction_fk, component, date, count) VALUES (1, 'a', current_date, 7)");
                    if (failFirst) {
                        // Fail after interfaces and reaction assignments have already been changed.
                        jdbc.execute("CREATE FUNCTION fail_topic_update() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'injected migration failure'; END $$");
                        jdbc.execute("CREATE TRIGGER fail_topic_update BEFORE UPDATE ON action FOR EACH ROW EXECUTE FUNCTION fail_topic_update()");
                        assertThatThrownBy(latest::migrate).hasStackTraceContaining("injected migration failure");
                        assertThat(jdbc.queryForObject("SELECT enabled FROM topic_identity_state WHERE id=1", Boolean.class)).isFalse();
                        assertThat(jdbc.queryForObject("SELECT count(*) FROM interface", Integer.class)).isEqualTo(4);
                        assertThat(jdbc.queryForList("SELECT interface_id FROM reaction ORDER BY id", Long.class))
                                .containsExactly(100L, 100L, 100L, 200L, 300L, 100L, 100L, 400L);
                        assertThat(jdbc.queryForList("SELECT interface_id FROM action ORDER BY id", Long.class))
                                .containsExactly(100L, 100L, 300L, 100L, 100L);
                        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_constraint WHERE conname='unique_type_fqn' AND connamespace=?::regnamespace", Integer.class, schema)).isEqualTo(1);
                        jdbc.execute("DROP TRIGGER fail_topic_update ON action");
                    }
                    latest.migrate();
                    assertThat(jdbc.queryForObject("SELECT enabled FROM topic_identity_state WHERE id=1", Boolean.class)).isTrue();
                    assertThat(jdbc.queryForList("SELECT i.fqn FROM reaction r JOIN interface i ON i.id=r.interface_id ORDER BY r.id", String.class))
                            .containsExactly("topic-a:Shared/variant", "topic-b:Shared/variant", ":Shared/variant", "service GET /", "commands%3Ain%25:DoWork", ":Shared/variant", ":Shared/variant", "loud:Loud");
                    // The migration must build the same FQNs as the service, or a new identification would not find them
                    assertThat(jdbc.queryForList("SELECT i.fqn FROM reaction r JOIN interface i ON i.id=r.interface_id WHERE r.id IN (5, 7, 8) ORDER BY r.id", String.class))
                            .containsExactly(MessageInterfaceFqn.encode("commands:in%", "DoWork"),
                                    MessageInterfaceFqn.encode(null, "Shared/variant"), MessageInterfaceFqn.encode("loud", "Loud"));
                    assertThat(jdbc.queryForList("SELECT i.fqn FROM action a JOIN interface i ON i.id=a.interface_id ORDER BY a.id", String.class))
                            .containsExactly("topic-b:Shared/variant", "topic-a:Shared/variant", "commands-out:DoWork", ":Shared/variant", ":Shared/variant");
                    assertThat(jdbc.queryForObject("SELECT r.interface_id = a.interface_id FROM reaction r, action a WHERE r.id=1 AND a.id=2", Boolean.class)).isTrue();
                    assertThat(jdbc.queryForObject("SELECT count FROM observed_reaction WHERE reaction_fk=1", Integer.class)).isEqualTo(7);
                    assertThat(jdbc.queryForObject("SELECT count FROM observed_reactions_aggregated WHERE reaction_fk=1", Integer.class)).isEqualTo(7);
                    assertThat(jdbc.queryForObject("SELECT count(*) FROM observation_property", Integer.class)).isEqualTo(10);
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
