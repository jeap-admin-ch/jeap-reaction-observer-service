package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.domain.ReportEntrySkipReason;
import ch.admin.bit.jeap.reaction.observer.domain.models.ObservedReaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.Reaction;

import java.util.Map;
import java.util.List;

/**
 * What of a report can be stored, as the domain objects both inputs store, and what was skipped.
 *
 * @param idempotenceId the idempotence id of the counts, {@code http_<reportId>}
 * @param definitions   the valid definitions, at most one per reaction
 * @param counts        the valid counts
 * @param skipped       how many parts of entries were skipped, per reason
 */
public record ValidatedReport(String idempotenceId, List<Reaction> definitions, List<ObservedReaction> counts,
                              Map<ReportEntrySkipReason, Integer> skipped) {

    /** The prefix of the idempotence id of a report, which tells it apart from the id of an event. */
    public static final String IDEMPOTENCE_ID_PREFIX = "http_";

    public int skippedTotal() {
        return skipped.values().stream().mapToInt(Integer::intValue).sum();
    }
}
