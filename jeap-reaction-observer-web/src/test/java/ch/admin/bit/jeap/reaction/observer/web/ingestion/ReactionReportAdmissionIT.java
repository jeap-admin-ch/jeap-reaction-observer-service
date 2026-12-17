package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.web.HttpIngestionTestBase;
import ch.admin.bit.jeap.reaction.observer.web.ExampleReports;
import ch.admin.bit.jeap.reaction.observer.domain.ObservedReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import ch.admin.bit.jeap.reaction.observer.domain.ReportEntrySkipReason;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static ch.admin.bit.jeap.reaction.observer.web.ExampleReports.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * What a reporter is answered when the service cannot take or store a report: overload, transient and other
 * technical errors. The base class allows 2 reports at a time and asks to retry after 3 seconds.
 */
class ReactionReportAdmissionIT extends HttpIngestionTestBase {

    private static final int TIMEOUT_SECONDS = 30;

    @MockitoSpyBean
    private ReactionReportStore store;

    @MockitoSpyBean
    private ObservedReactionRepository observedReactionRepository;

    @MockitoSpyBean
    private ReactionObserverMetrics metrics;

    @Test
    void moreReportsThanAllowedAtATime_areAnsweredWith429AndRetryAfter() throws Exception {
        CountDownLatch bothStoring = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            bothStoring.countDown();
            assertThat(release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).when(store).store(any());

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> storing = List.of(
                    executor.submit(() -> reportStatus(load(FULL))),
                    executor.submit(() -> reportStatus(load(TRIGGER_ONLY))));
            assertThat(bothStoring.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();

            report(load(ACTION_ONLY), REPORT_ROLE)
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().string(HttpHeaders.RETRY_AFTER, "3"))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(429))
                    .andExpect(jsonPath("$.instance").value(startsWith(REPORTS_PATH + "/")))
                    // The filter runs within the span of the request
                    .andExpect(jsonPath("$.traceId").value(matchesPattern("[0-9a-f]{32}")));

            release.countDown();
            for (Future<Integer> report : storing) {
                assertThat(report.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(204);
            }
        }
        // The permits are released again
        report(load(ACTION_ONLY), REPORT_ROLE).andExpect(status().isNoContent());
    }

    @Test
    void transientDatabaseError_isAnsweredWith503AndRetryAfter() throws Exception {
        doThrow(new CannotAcquireLockException("deadlock detected")).when(store).store(any());

        reportExample(FULL)
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "3"))
                .andExpect(jsonPath("$.traceId").value(matchesPattern("[0-9a-f]{32}")));
    }

    @Test
    void errorAnswersOfTheController_carryTheTraceId() throws Exception {
        reportExample(UNKNOWN_SCHEMA_VERSION)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.traceId").value(matchesPattern("[0-9a-f]{32}")));
        reportExample(FULL).andExpect(status().isNoContent());
        reportWithId(ExampleReports.reportId(FULL), load(TRIGGER_ONLY), REPORT_ROLE)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.traceId").value(matchesPattern("[0-9a-f]{32}")));
    }

    @Test
    void reportWithoutTheReportRole_isAnswered403WithTheTraceId() throws Exception {
        report(load(FULL), READ_ROLE)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.traceId").value(matchesPattern("[0-9a-f]{32}")));
    }

    @Test
    void attemptThatIsRolledBack_doesNotCountItsSkippedEntries_andTheNextAttemptCountsThemOnce() throws Exception {
        doThrow(new CannotAcquireLockException("deadlock detected")).doCallRealMethod()
                .when(observedReactionRepository).saveAll(anyString(), anyList());

        reportExample(INVALID_NEXT_TO_VALID).andExpect(status().isServiceUnavailable());
        verify(metrics, never()).reportEntriesSkipped(any(), anyInt());

        reportExample(INVALID_NEXT_TO_VALID).andExpect(status().isNoContent());
        verify(metrics, times(1)).reportEntriesSkipped(ReportEntrySkipReason.INVALID_COUNT, 1);
    }

    @Test
    void technicalErrorWhileStoringTheCounts_rollsBackTheDefinitions() {
        doThrow(new IllegalStateException("broken")).when(observedReactionRepository).saveAll(anyString(), anyList());

        // MockMvc hands an unhandled exception to the test, where a servlet container answers 500
        assertThatThrownBy(() -> reportExample(FULL)).hasRootCauseInstanceOf(IllegalStateException.class);

        assertThat(reactions()).isZero();
        assertThat(count("select count(*) from action")).isZero();
    }

    private int reportStatus(String json) throws Exception {
        return report(json, REPORT_ROLE).andReturn().getResponse().getStatus();
    }
}
