package ch.admin.bit.jeap.reaction.observer.web.ingestion;

/**
 * The envelope of a report is invalid, so nothing of it can be stored. Answered with {@code 400}; repeating the
 * report does not help.
 */
public class InvalidReportException extends RuntimeException {

    public InvalidReportException(String message) {
        super(message);
    }
}
