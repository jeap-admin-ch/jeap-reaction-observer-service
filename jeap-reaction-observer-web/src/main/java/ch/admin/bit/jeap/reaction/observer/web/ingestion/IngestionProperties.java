package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * The limits of the input of reaction reports over HTTP. The defaults are in
 * {@code reactionObserverDefaultProperties.properties}.
 *
 * @param maxReportSize        the largest body accepted; a larger one is answered with {@code 413}. The ingress in
 *                             front of the service has to accept at least as much.
 * @param maxConcurrentReports how many reports one instance stores at the same time; another one is answered with
 *                             {@code 429}. Each holds a database connection while it is stored, so it has to stay
 *                             well below the size of the connection pool.
 * @param retryAfter           what {@code Retry-After} asks a reporter to wait before it repeats a report that was
 *                             answered with {@code 429} or {@code 503}
 */
@ConfigurationProperties(prefix = "jeap.reaction.observer.service.ingestion")
public record IngestionProperties(DataSize maxReportSize, int maxConcurrentReports, Duration retryAfter) {

    public IngestionProperties {
        if (maxReportSize == null || maxReportSize.toBytes() < 1) {
            throw new IllegalStateException("jeap.reaction.observer.service.ingestion.max-report-size must be set " +
                                            "and positive, got " + maxReportSize);
        }
        if (maxConcurrentReports < 1) {
            throw new IllegalStateException("jeap.reaction.observer.service.ingestion.max-concurrent-reports must " +
                                            "be at least 1, got " + maxConcurrentReports);
        }
        if (retryAfter == null || retryAfter.isNegative()) {
            throw new IllegalStateException("jeap.reaction.observer.service.ingestion.retry-after must be set and " +
                                            "not negative, got " + retryAfter);
        }
    }

    /** The value of the header {@code Retry-After}: whole seconds, at least 1. */
    public String retryAfterHeaderValue() {
        return Long.toString(Math.max(1, (retryAfter.toMillis() + 999) / 1000));
    }
}
