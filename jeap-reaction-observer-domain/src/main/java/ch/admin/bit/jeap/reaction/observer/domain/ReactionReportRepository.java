package ch.admin.bit.jeap.reaction.observer.domain;

import java.time.ZonedDateTime;
import java.util.UUID;

/**
 * The reaction reports received over HTTP, by their report id: whether a report is new, a repetition of a stored
 * one, or a conflicting report under the id of a stored one.
 */
public interface ReactionReportRepository {

    /**
     * Records the report as received, in the transaction of the caller, unless a report with its id is recorded
     * already. A repetition that arrives while the first attempt is still being stored waits until that attempt
     * commits or rolls back.
     *
     * @param contentHash a hash of the content of the report, which tells a repetition from a conflicting report
     */
    Registration register(UUID reportId, String component, String contentHash, ZonedDateTime receivedAt);

    /**
     * Deletes the reports received before the given time, in batches of the given size that each commit on their
     * own, until none are left or {@code maxDeletions} have been deleted. Returns the number of deleted reports.
     */
    long deleteReceivedBefore(ZonedDateTime before, int batchSize, int maxDeletions);

    enum Registration {
        /** No report with this id was recorded: the report is recorded now and its content has to be stored. */
        NEW,
        /** A report with this id and the same content is recorded: its content is stored already. */
        REPETITION,
        /** A report with this id but other content is recorded: the report is not stored. */
        CONFLICT
    }
}
