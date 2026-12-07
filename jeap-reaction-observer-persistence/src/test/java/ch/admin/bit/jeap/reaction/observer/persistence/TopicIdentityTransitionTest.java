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
import java.sql.Connection;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PersistenceAutoConfiguration.class)
@MockitoBean(types = ReactionObserverMetrics.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TopicIdentityTransitionTest extends PostgresTestContainerBase {
    @Autowired
    private DataSource dataSource;

    @Test
    void activationWaitsForLegacyModeWritersAndNewWritersWaitForActivation() throws Exception {
        String schema = "topic_transition_test";
        Flyway flyway = preparationSchema(schema);
        try (var writer = connection(schema); var activation = connection(schema)) {
            try {
                var oldWriter = jdbc(writer);
                var switcher = jdbc(activation);
                assertThat(oldWriter.queryForObject("SELECT enabled FROM topic_identity_state WHERE id=1 FOR SHARE", Boolean.class)).isFalse();
                switcher.execute("SET LOCAL lock_timeout = '100ms'");
                assertThatThrownBy(() -> switcher.queryForObject("SELECT enabled FROM topic_identity_state WHERE id=1 FOR UPDATE", Boolean.class))
                        .hasMessageContaining("lock timeout");
                activation.rollback();
                oldWriter.execute("INSERT INTO interface(id, type, fqn) VALUES (10000, 'event', 'BeforeSwitch')");
                writer.commit();

                switcher.queryForObject("SELECT enabled FROM topic_identity_state WHERE id=1 FOR UPDATE", Boolean.class);
                switcher.update("UPDATE topic_identity_state SET enabled=true WHERE id=1");
                oldWriter.execute("SET LOCAL lock_timeout = '100ms'");
                assertThatThrownBy(() -> oldWriter.queryForObject("SELECT enabled FROM topic_identity_state WHERE id=1 FOR SHARE", Boolean.class))
                        .hasMessageContaining("lock timeout");
                writer.rollback();
                activation.commit();

                assertThat(oldWriter.queryForObject("SELECT enabled FROM topic_identity_state WHERE id=1 FOR SHARE", Boolean.class)).isTrue();
                oldWriter.execute("INSERT INTO interface(id, type, fqn) VALUES (10001, 'event', 'topic-a:BeforeSwitch'), (10002, 'event', 'topic-b:BeforeSwitch')");
                writer.commit();
            } finally {
                writer.rollback();
                activation.rollback();
                writer.setSchema("public");
                activation.setSchema("public");
            }
        } finally {
            flyway.clean();
        }
    }

    private Flyway preparationSchema(String schema) {
        Flyway flyway = Flyway.configure().dataSource(dataSource).defaultSchema(schema).schemas(schema)
                .locations("classpath:db/migration/common").target("1.11.0")
                .cleanDisabled(false).load();
        flyway.migrate();
        return flyway;
    }

    private Connection connection(String schema) throws SQLException {
        Connection connection = dataSource.getConnection();
        connection.setSchema(schema);
        connection.setAutoCommit(false);
        return connection;
    }

    private static JdbcTemplate jdbc(Connection connection) {
        return new JdbcTemplate(new SingleConnectionDataSource(connection, true));
    }
}
