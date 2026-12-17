package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.domain.ReportEntrySkipReason;
import ch.admin.bit.jeap.reaction.observer.domain.models.ObservedReaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.Reaction;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What of a report can be stored, as the domain objects both inputs store, and what was skipped.
 *
 * @param reportId    the id of the report, a UUID version 7
 * @param component   the reporting component
 * @param contentHash a hash of the content of the report, which tells a repetition from a conflicting report
 * @param receivedAt  when the service received the report
 * @param definitions the valid definitions, at most one per reaction
 * @param counts      the valid counts
 * @param skipped     how many parts of entries were skipped, per reason
 */
public record ValidatedReport(UUID reportId, String component, String contentHash, ZonedDateTime receivedAt,
                              List<Reaction> definitions, List<ObservedReaction> counts,
                              Map<ReportEntrySkipReason, Integer> skipped) {

    /** The prefix of the idempotence id of a report, which tells it apart from the id of an event. */
    private static final String IDEMPOTENCE_ID_PREFIX = "http_";

    /** The idempotence id of the counts, {@code http_<reportId>} with the report id in lower case. */
    public String idempotenceId() {
        return IDEMPOTENCE_ID_PREFIX + reportId;
    }

    public int skippedTotal() {
        return skipped.values().stream().mapToInt(Integer::intValue).sum();
    }
}
