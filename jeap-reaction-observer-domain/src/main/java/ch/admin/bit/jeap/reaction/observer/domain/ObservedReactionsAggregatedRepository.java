package ch.admin.bit.jeap.reaction.observer.domain;

import ch.admin.bit.jeap.reaction.observer.domain.models.ReactionStatistics;

import java.time.LocalDate;
import java.util.Map;

public interface ObservedReactionsAggregatedRepository {

    /**
     * Adds up the counts of the day per reaction. The daily count gets the highest reaction model version among
     * the counts of the day that are greater than zero, and none when there is no such count: a count of zero does
     * not say that its model version executed the reaction.
     */
    void aggregateObservedReactionsForDay(LocalDate date);

    void deleteAggregatedDataOlderThan(LocalDate date);

    /**
     * The statistics per reaction id (reaction_fk) of all reactions that were reported on or after the given date:
     * those with a daily count, also one of zero.
     * Reactions without a daily count since then are not returned and are therefore not presented in the
     * reaction graph.
     */
    Map<Long, ReactionStatistics> getStatisticsPerReaction(LocalDate fromDate);

    Map<String, LocalDate> getLastObservedReactionDatePerComponent();
}
