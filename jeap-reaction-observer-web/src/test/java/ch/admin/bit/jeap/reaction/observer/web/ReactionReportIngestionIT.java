package ch.admin.bit.jeap.reaction.observer.web;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import ch.admin.bit.jeap.reaction.observer.domain.ReportEntrySkipReason;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static ch.admin.bit.jeap.reaction.observer.web.ExampleReports.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The cases of the contract of the input, with the example reports reporters check against as well. */
class ReactionReportIngestionIT extends HttpIngestionTestBase {

    @MockitoSpyBean
    private ReactionObserverMetrics metrics;

    @Test
    void fullReactionWithDefinition_createsTheReactionAndStoresItsCount() throws Exception {
        reportExample(FULL).andExpect(status().isNoContent());

        assertThat(reactionsWithId(FULL_REACTION_ID)).isOne();
        assertThat(count("select count(*) from action a join reaction r on a.reaction_id = r.id where r.reaction_id = ?",
                FULL_REACTION_ID)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("select system from reaction where reaction_id = ?", String.class,
                FULL_REACTION_ID)).isEqualTo("jme");
        assertThat(jdbcTemplate.queryForObject("select last_identified_by_model_version from reaction where reaction_id = ?",
                Integer.class, FULL_REACTION_ID)).isEqualTo(2);
        assertThat(countedOfReport(reportId(FULL))).isEqualTo(42);
        assertThat(count("select count(*) from interface where type = 'event' and fqn = ?",
                "jme-ros-order-submitted:JmeRosOrderSubmittedEvent")).isOne();
    }

    @Test
    void triggerOnlyAndActionOnly_areCreatedWithTheirCounts() throws Exception {
        reportExample(TRIGGER_ONLY).andExpect(status().isNoContent());
        reportExample(ACTION_ONLY).andExpect(status().isNoContent());

        assertThat(reactions()).isEqualTo(2);
        assertThat(countedOfReport(reportId(TRIGGER_ONLY))).isEqualTo(3);
        assertThat(countedOfReport(reportId(ACTION_ONLY))).isEqualTo(1);
        assertThat(count("select count(*) from reaction where reaction_id = '#scheduledCleanup' and interface_id is null"))
                .isOne();
    }

    @Test
    void countWithoutDefinition_ofAKnownReaction_isStored() throws Exception {
        reportExample(FULL).andExpect(status().isNoContent());

        reportExample(KNOWN_WITHOUT_DEFINITION).andExpect(status().isNoContent());

        assertThat(countedOfReport(reportId(KNOWN_WITHOUT_DEFINITION))).isEqualTo(17);
    }

    @Test
    void countWithoutDefinition_ofAnUnknownReaction_isSkipped() throws Exception {
        reportExample(UNKNOWN_WITHOUT_DEFINITION).andExpect(status().isNoContent());

        assertThat(countRowsOfReport(reportId(UNKNOWN_WITHOUT_DEFINITION))).isZero();
        verify(metrics).unknownReactionCountsSkipped(1);
    }

    @Test
    void unknownObservationTypeAndModelVersion3_areStoredAsAGenericInterface() throws Exception {
        reportExample(UNKNOWN_TYPE).andExpect(status().isNoContent());

        assertThat(count("select count(*) from interface where type = 'grpc_call' and fqn = 'jme-ros-stock-service/Reserve'"))
                .isOne();
        assertThat(count("select count(*) from observed_reaction where reaction_model_version = 3")).isOne();
    }

    @Test
    void invalidEntryNextToAValidOne_storesTheValidOne() throws Exception {
        reportExample(INVALID_NEXT_TO_VALID).andExpect(status().isNoContent());

        assertThat(reactionsWithId("event:JmeRosOrderShippedEvent#valid")).isOne();
        assertThat(countedOfReport(reportId(INVALID_NEXT_TO_VALID))).isEqualTo(6);
        verify(metrics).reportEntriesSkipped(ReportEntrySkipReason.INVALID_COUNT, 1);
    }

    @Test
    void invalidDefinitionOfAKnownReaction_leavesTheDefinitionAndStoresTheCount() throws Exception {
        reportExample(FULL).andExpect(status().isNoContent());

        reportExample(INVALID_DEFINITION_OF_KNOWN).andExpect(status().isNoContent());

        assertThat(reactionsWithId(FULL_REACTION_ID)).isOne();
        assertThat(jdbcTemplate.queryForObject("select trigger_id from reaction where reaction_id = ?", String.class,
                FULL_REACTION_ID)).isEqualTo("event:JmeRosOrderSubmittedEvent");
        assertThat(countedOfReport(reportId(INVALID_DEFINITION_OF_KNOWN))).isEqualTo(9);
        verify(metrics).reportEntriesSkipped(ReportEntrySkipReason.INVALID_DEFINITION, 1);
    }

    @Test
    void validDefinitionWithAnInvalidCount_storesTheDefinitionOnly() throws Exception {
        reportExample(VALID_DEFINITION_INVALID_COUNT).andExpect(status().isNoContent());

        assertThat(reactionsWithId("event:JmeRosOrderPaidEvent#invalidCount")).isOne();
        assertThat(countRowsOfReport(reportId(VALID_DEFINITION_INVALID_COUNT))).isZero();
        verify(metrics).reportEntriesSkipped(ReportEntrySkipReason.VALUE_OUT_OF_RANGE, 1);
    }

    @Test
    void invalidEnvelope_isRejected_andNothingIsStored() throws Exception {
        reportExample(WITHOUT_REPORT_ID).andExpect(status().isBadRequest());
        reportExample(UNKNOWN_SCHEMA_VERSION).andExpect(status().isBadRequest());

        assertThat(reactions()).isZero();
        assertThat(count("select count(*) from observed_reaction")).isZero();
    }

    @Test
    void reportThatIsNotJsonOfTheExpectedTypes_isRejected() throws Exception {
        report("{\"schemaVersion\": 1, \"entries\": \"not a list\"}", REPORT_ROLE).andExpect(status().isBadRequest());
        report("not json", REPORT_ROLE).andExpect(status().isBadRequest());
        report(ExampleReports.load(FULL).replace("\"2026-11-20T10:05:00+01:00\"", "\"2026-11-20T10:05:00\""),
                REPORT_ROLE).andExpect(status().isBadRequest());
    }

    @Test
    void repetitionOfAReport_doesNotCountTwice() throws Exception {
        reportExample(FULL).andExpect(status().isNoContent());
        reportExample(FULL).andExpect(status().isNoContent());

        assertThat(reactionsWithId(FULL_REACTION_ID)).isOne();
        assertThat(countRowsOfReport(reportId(FULL))).isOne();
        assertThat(countedOfReport(reportId(FULL))).isEqualTo(42);
    }

    @Test
    void knownDefinition_updatesOnlyTheReactionModelVersion() throws Exception {
        reportExample(FULL).andExpect(status().isNoContent());
        var identifiedAt = jdbcTemplate.queryForObject("select identified_at from reaction where reaction_id = ?",
                OffsetDateTime.class, FULL_REACTION_ID);

        report(withModelVersion(FULL, 3), REPORT_ROLE).andExpect(status().isNoContent());

        assertThat(reactionsWithId(FULL_REACTION_ID)).isOne();
        assertThat(jdbcTemplate.queryForObject("select last_identified_by_model_version from reaction where reaction_id = ?",
                Integer.class, FULL_REACTION_ID)).isEqualTo(3);
        assertThat(jdbcTemplate.queryForObject("select identified_at from reaction where reaction_id = ?",
                OffsetDateTime.class, FULL_REACTION_ID)).isEqualTo(identifiedAt);
        assertThat(count("select count(*) from action")).isEqualTo(2);
    }

    @Test
    void intervalAcrossMidnight_isAssignedToTheDayOfItsStart() throws Exception {
        reportExample(ACROSS_MIDNIGHT).andExpect(status().isNoContent());

        LocalDate expected = OffsetDateTime.parse("2026-11-20T23:57:00+01:00")
                .atZoneSameInstant(ZoneId.systemDefault()).toLocalDate();
        assertThat(jdbcTemplate.queryForObject("select observation_date from observed_reaction where idempotence_id = ?",
                LocalDate.class, "http_" + reportId(ACROSS_MIDNIGHT))).isEqualTo(expected);
    }

    @Test
    void roles_onlyTheReportRoleMayReport() throws Exception {
        report(ExampleReports.load(FULL), READ_ROLE).andExpect(status().isForbidden());
        report(ExampleReports.load(FULL), WRITE_ROLE).andExpect(status().isForbidden());
        report(ExampleReports.load(FULL)).andExpect(status().isForbidden());

        assertThat(reactions()).isZero();
    }

    /** In a test of its own: a token given to MockMvc stays in the security context of the test until it ends. */
    @Test
    void roles_withoutToken_isUnauthorized() throws Exception {
        mvc.perform(post(REPORTS_PATH).contentType(MediaType.APPLICATION_JSON).content(ExampleReports.load(FULL)))
                .andExpect(status().isUnauthorized());

        assertThat(reactions()).isZero();
    }

    @Test
    void reportLargerThanTheLimit_isRejected() throws Exception {
        String large = ExampleReports.load(FULL).replace("\"props\": {}",
                "\"props\": {\"padding\": \"" + "x".repeat(1000) + "\"}");
        StringBuilder entries = new StringBuilder();
        while (entries.length() < 70 * 1024) {
            entries.append(large, large.indexOf("{", large.indexOf("\"entries\"")), large.lastIndexOf("]")).append(',');
        }
        String body = large.substring(0, large.indexOf("[", large.indexOf("\"entries\"")) + 1)
                      + entries.substring(0, entries.length() - 1) + "]}";

        report(body, REPORT_ROLE).andExpect(status().isContentTooLarge());

        assertThat(reactions()).isZero();
    }

    /**
     * Two reporters - replicas of the same component - report the same new reaction at the same moment. Neither is
     * refused, the reaction is stored once, and both counts are stored. The race itself is forced in
     * {@code ReactionRepositoryImplConcurrencyTest}; here it is the answer the reporters get.
     */
    @Test
    void concurrentReportsOfTheSameNewReaction_areBothStored() throws Exception {
        String first = withNewReportId(FULL);
        String second = withNewReportId(FULL);
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Integer> a = executor.submit(() -> statusOf(first, start));
            Future<Integer> b = executor.submit(() -> statusOf(second, start));

            assertThat(List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS))).containsOnly(204);
        }

        assertThat(reactionsWithId(FULL_REACTION_ID)).isEqualTo(1);
        assertThat(countRowsOfReport(reportIdOf(first))).isEqualTo(1);
        assertThat(countRowsOfReport(reportIdOf(second))).isEqualTo(1);
    }

    private static String reportIdOf(String json) {
        return JsonMapper.builder().build().readTree(json).get("reportId").asString();
    }

    private int statusOf(String json, CyclicBarrier start) throws Exception {
        start.await(10, TimeUnit.SECONDS);
        return report(json, REPORT_ROLE).andReturn().getResponse().getStatus();
    }
}
