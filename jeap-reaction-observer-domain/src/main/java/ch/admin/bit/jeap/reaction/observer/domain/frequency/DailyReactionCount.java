package ch.admin.bit.jeap.reaction.observer.domain.frequency;

import java.time.LocalDate;

/**
 * The daily count of one reaction on one day.
 *
 * @param count        the highest count among the rows of the day
 * @param modelVersion the highest reaction model version of the day, null when not known
 * @param rows         the number of rows the day has; more than one when it was aggregated again
 */
public record DailyReactionCount(long reactionId, String component, String system, LocalDate date, long count,
                                 Integer modelVersion, int rows) {
}
