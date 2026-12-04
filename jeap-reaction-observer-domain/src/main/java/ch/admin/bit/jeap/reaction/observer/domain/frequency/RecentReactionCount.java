package ch.admin.bit.jeap.reaction.observer.domain.frequency;

import java.time.Instant;

/**
 * The raw counts of one reaction within one bucket.
 *
 * @param count                      the sum of the counts
 * @param reports                    the number of reports, summed over all instances of the emitter
 * @param withUnidentifiedActions    the number of executions with at least one action the emitter could not identify
 * @param lastReportEnd              the end of the latest reporting interval in the bucket
 * @param lastCountedEnd             the end of the latest reporting interval with a count above zero, or null
 */
public record RecentReactionCount(long reactionId, String component, String system, Instant bucketStart, long count,
                                  long reports, long withUnidentifiedActions, Instant lastReportEnd,
                                  Instant lastCountedEnd) {
}
