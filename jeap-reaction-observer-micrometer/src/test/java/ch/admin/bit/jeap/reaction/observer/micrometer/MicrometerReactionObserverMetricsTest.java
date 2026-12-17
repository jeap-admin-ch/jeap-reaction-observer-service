package ch.admin.bit.jeap.reaction.observer.micrometer;

import ch.admin.bit.jeap.reaction.observer.domain.ReportEntrySkipReason;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static ch.admin.bit.jeap.reaction.observer.micrometer.MicrometerReactionObserverMetrics.SKIPPED_REPORT_ENTRIES;
import static ch.admin.bit.jeap.reaction.observer.micrometer.MicrometerReactionObserverMetrics.UNKNOWN_REACTION_COUNTS;
import static ch.admin.bit.jeap.reaction.observer.micrometer.MicrometerReactionObserverMetrics.UNPARSABLE_INTERFACES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MicrometerReactionObserverMetricsTest {

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final MicrometerReactionObserverMetrics metrics = new MicrometerReactionObserverMetrics(meterRegistry);

    @Test
    void reportEntriesSkipped_isRegisteredAtZero_forEveryReason_andAccumulatesPerReason() {
        for (ReportEntrySkipReason reason : ReportEntrySkipReason.values()) {
            assertThat(skippedReportEntries(reason).count()).isZero();
        }

        metrics.reportEntriesSkipped(ReportEntrySkipReason.INVALID_DEFINITION, 2);
        metrics.reportEntriesSkipped(ReportEntrySkipReason.INVALID_DEFINITION, 1);
        metrics.reportEntriesSkipped(ReportEntrySkipReason.VALUE_OUT_OF_RANGE, 0);

        assertThat(skippedReportEntries(ReportEntrySkipReason.INVALID_DEFINITION).count()).isEqualTo(3);
        assertThat(skippedReportEntries(ReportEntrySkipReason.VALUE_OUT_OF_RANGE).count()).isZero();
        assertThat(meterRegistry.find(SKIPPED_REPORT_ENTRIES).counters()).hasSize(ReportEntrySkipReason.values().length);
    }

    private Counter skippedReportEntries(ReportEntrySkipReason reason) {
        return meterRegistry.get(SKIPPED_REPORT_ENTRIES).tag("reason", reason.tag()).counter();
    }

    @Test
    void unknownReactionCountsSkipped_isRegisteredAtZero_beforeTheFirstSkip() {
        assertThat(unknownReactionCounts().count()).isZero();
    }

    @Test
    void unknownReactionCountsSkipped_accumulates_andIgnoresNonPositiveValues() {
        metrics.unknownReactionCountsSkipped(3);
        metrics.unknownReactionCountsSkipped(2);
        metrics.unknownReactionCountsSkipped(0);

        assertThat(unknownReactionCounts().count()).isEqualTo(5);
    }

    @Test
    void unparsableInterface_accumulatesOnTheSameCounter_perType_insteadOfRegisteringANewOneEveryTime() {
        metrics.unparsableInterface("event");
        metrics.unparsableInterface("EVENT");
        metrics.unparsableInterface("http_request");

        assertThat(unparsableInterfaces("event").count()).isEqualTo(2);
        assertThat(unparsableInterfaces("http_request").count()).isEqualTo(1);
        assertThat(meterRegistry.find(UNPARSABLE_INTERFACES).counters()).hasSize(3);
    }

    @Test
    void unparsableInterface_isRegisteredAtZero_forEveryKnownType_beforeTheFirstOccurrence() {
        for (String type : new String[]{"event", "command", "http_request"}) {
            assertThat(unparsableInterfaces(type).count()).isZero();
        }
    }

    @Test
    void unparsableInterface_rejectsATypeItHasNoCounterFor() {
        assertThatThrownBy(() -> metrics.unparsableInterface("scheduled"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private Counter unknownReactionCounts() {
        return meterRegistry.find(UNKNOWN_REACTION_COUNTS).counter();
    }

    private Counter unparsableInterfaces(String type) {
        return meterRegistry.find(UNPARSABLE_INTERFACES).tag("type", type).counter();
    }
}
