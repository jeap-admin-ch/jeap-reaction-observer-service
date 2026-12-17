package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionReportRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionReportRepository.Registration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Runs without the transaction {@link DataJpaTest} wraps around each test: the tests let two transactions register
 * the same report, and the delete commits every batch. Each test removes everything it committed.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PersistenceAutoConfiguration.class)
@MockitoBean(types = ReactionObserverMetrics.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ReactionReportRepositoryImplTest extends PostgresTestContainerBase {

    private static final String COMPONENT = "jme-ros-order-service";
    private static final int TIMEOUT_SECONDS = 30;

    @Autowired
    private ReactionReportRepository repository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void deleteCommittedRows() {
        jdbcTemplate.execute("TRUNCATE reaction_report");
    }

    @Test
    void register_newReport_repetition_andConflict() {
        UUID reportId = UUID.randomUUID();

        assertThat(register(reportId, "hash-a")).isEqualTo(Registration.NEW);
        assertThat(register(reportId, "hash-a")).isEqualTo(Registration.REPETITION);
        assertThat(register(reportId, "hash-b")).isEqualTo(Registration.CONFLICT);
        assertThat(register(UUID.randomUUID(), "hash-a")).isEqualTo(Registration.NEW);
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void register_withoutTransaction_isRefused() {
        assertThatThrownBy(() -> repository.register(UUID.randomUUID(), COMPONENT, "hash", ZonedDateTime.now()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    /** The case of a reporter that repeats a report while the service is still storing its first attempt. */
    @Test
    void register_whileTheFirstAttemptIsNotCommitted_waitsAndIsARepetition() throws Exception {
        assertThat(registerWhileAnotherAttemptIsOpen(true)).isEqualTo(Registration.REPETITION);
        assertThat(rows()).isOne();
    }

    @Test
    void register_whenTheFirstAttemptRollsBack_isNew() throws Exception {
        assertThat(registerWhileAnotherAttemptIsOpen(false)).isEqualTo(Registration.NEW);
        assertThat(rows()).isOne();
    }

    @Test
    void deleteReceivedBefore_deletesTheOlderReportsInBatches() {
        ZonedDateTime now = ZonedDateTime.now();
        for (int i = 0; i < 5; i++) {
            register(UUID.randomUUID(), "hash", now.minusDays(2));
        }
        UUID recent = UUID.randomUUID();
        register(recent, "hash", now);

        assertThat(repository.deleteReceivedBefore(now.minusDays(1), 2, 500000)).isEqualTo(5);
        assertThat(jdbcTemplate.queryForList("select report_id from reaction_report", UUID.class))
                .containsExactly(recent);
    }

    @Test
    void deleteReceivedBefore_stopsAtTheMaximum() {
        ZonedDateTime now = ZonedDateTime.now();
        for (int i = 0; i < 5; i++) {
            register(UUID.randomUUID(), "hash", now.minusDays(2));
        }

        assertThat(repository.deleteReceivedBefore(now, 2, 3)).isEqualTo(3);
        assertThat(rows()).isEqualTo(2);
    }

    /**
     * A first attempt registers the report and keeps its transaction open; a second attempt with the same id and
     * content registers it meanwhile. The first then commits or rolls back.
     */
    private Registration registerWhileAnotherAttemptIsOpen(boolean firstCommits) throws Exception {
        UUID reportId = UUID.randomUUID();
        CountDownLatch firstRegistered = new CountDownLatch(1);
        CountDownLatch finishFirst = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Registration> first = executor.submit(() -> new TransactionTemplate(transactionManager).execute(tx -> {
                Registration registration = repository.register(reportId, COMPONENT, "hash", ZonedDateTime.now());
                firstRegistered.countDown();
                awaitLatch(finishFirst);
                if (!firstCommits) {
                    tx.setRollbackOnly();
                }
                return registration;
            }));
            assertThat(firstRegistered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();

            Future<Registration> second = executor.submit(() -> register(reportId, "hash"));
            // The second attempt waits for the lock of the first one's row
            await().atMost(TIMEOUT_SECONDS, TimeUnit.SECONDS).until(this::waitsForALock);
            assertThat(second.isDone()).isFalse();

            finishFirst.countDown();
            assertThat(first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(Registration.NEW);
            return second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private boolean waitsForALock() {
        Integer waiting = jdbcTemplate.queryForObject(
                "select count(*) from pg_stat_activity where wait_event_type = 'Lock' and datname = current_database()",
                Integer.class);
        return waiting != null && waiting > 0;
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            assertThat(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private Registration register(UUID reportId, String hash) {
        return register(reportId, hash, ZonedDateTime.now());
    }

    private Registration register(UUID reportId, String hash, ZonedDateTime receivedAt) {
        return new TransactionTemplate(transactionManager)
                .execute(tx -> repository.register(reportId, COMPONENT, hash, receivedAt));
    }

    private int rows() {
        Integer rows = jdbcTemplate.queryForObject("select count(*) from reaction_report", Integer.class);
        return rows == null ? 0 : rows;
    }
}
