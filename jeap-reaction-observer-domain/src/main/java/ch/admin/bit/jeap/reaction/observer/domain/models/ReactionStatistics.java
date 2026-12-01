package ch.admin.bit.jeap.reaction.observer.domain.models;

import java.time.LocalDate;

/**
 * What the daily counts of a reaction within the statistics window say about it. A reaction has statistics if it has
 * at least one daily count within the window, also one of zero.
 * <p>
 * Only a daily count <b>greater than zero</b> says that the reaction was executed. The median is over all daily
 * counts; the other values need such a count.
 *
 * @param median             the median of all daily counts within the window, also those of zero
 * @param lastObserved       the latest day with a count greater than zero, or null when there is none
 * @param maxModelVersion    the highest reaction model version of the daily counts, or null when none of them has
 *                           one. A daily count has the highest reaction model version among the counts of the day
 *                           that were greater than zero, and none when the day has no such count or its model
 *                           version is not known
 * @param lastModelVersion   the reaction model version of the daily count of the day {@code lastObserved}, the
 *                           highest should the day have been aggregated more than once; null when there is no such
 *                           count or it has no reaction model version
 * @param modelVersionsKnown whether there is a daily count greater than zero and every such count has a reaction
 *                           model version
 */
public record ReactionStatistics(int median, LocalDate lastObserved, Integer maxModelVersion,
                                 Integer lastModelVersion, boolean modelVersionsKnown) {

    /** Whether the reaction was executed within the window: it has a daily count greater than zero. */
    public boolean isObserved() {
        return lastObserved != null;
    }
}
