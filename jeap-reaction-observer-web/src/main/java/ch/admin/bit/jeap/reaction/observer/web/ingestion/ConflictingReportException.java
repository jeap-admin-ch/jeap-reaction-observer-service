package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import java.util.UUID;

/** A report with the id of a stored report but other content. Nothing of it is stored. */
public class ConflictingReportException extends RuntimeException {

    public ConflictingReportException(UUID reportId) {
        super("A report with the id " + reportId + " and other content is stored already");
    }
}
