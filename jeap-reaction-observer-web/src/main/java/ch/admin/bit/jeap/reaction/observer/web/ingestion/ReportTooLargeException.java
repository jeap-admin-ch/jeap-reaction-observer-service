package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import java.io.IOException;

/** The body of a report is larger than the configured limit: answered with {@code 413}. */
public class ReportTooLargeException extends IOException {

    public ReportTooLargeException(long maxBytes) {
        super("The report is larger than " + maxBytes + " bytes");
    }

    /** Whether the throwable is or was caused by a report that is too large. */
    public static boolean isCause(Throwable throwable) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (cause instanceof ReportTooLargeException) {
                return true;
            }
            if (cause.getCause() == cause) {
                return false;
            }
        }
        return false;
    }
}
