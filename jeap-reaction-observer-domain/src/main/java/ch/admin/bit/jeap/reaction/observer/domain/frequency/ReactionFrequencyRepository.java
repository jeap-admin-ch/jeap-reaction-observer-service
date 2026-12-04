package ch.admin.bit.jeap.reaction.observer.domain.frequency;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Read access to the counted observations of reactions, for questions about how often reactions were executed: the
 * daily aggregates of the statistics window and the raw counts that are not aggregated yet.
 */
public interface ReactionFrequencyRepository {

    /** The first and the last day with a daily aggregate, empty when nothing was aggregated yet. */
    Optional<DayRange> aggregatedDays();

    /** The days between the two dates (inclusive) on which any reaction has a daily aggregate. */
    Set<LocalDate> aggregatedDates(LocalDate from, LocalDate to);

    /**
     * The daily counts of the reactions matching the filter between the two dates (inclusive), one per reaction and
     * day. A day aggregated more than once has several rows; their highest count is returned, so that a second
     * aggregation of a day cannot double it.
     */
    List<DailyReactionCount> dailyCounts(LocalDate from, LocalDate to, ReactionFilter filter);

    /** The components with a daily aggregate (also one of zero) on or after the given day. */
    Set<String> componentsReportedOnOrAfter(LocalDate date);

    /** When each of the given reactions was first identified. */
    Map<Long, Instant> identifiedAt(Collection<Long> reactionIds);

    /** Every component a reaction was ever identified for, with its system and the number of its reactions. */
    List<IdentifiedComponent> identifiedComponents();

    /** The first day with a raw count that is still kept, empty when there is none. */
    Optional<LocalDate> firstRawCountDay();

    /**
     * The raw counts of the reactions matching the filter whose reporting interval starts within [from, to), summed
     * per reaction and bucket. Buckets are aligned to {@code from}.
     */
    List<RecentReactionCount> recentCounts(Instant from, Instant to, Duration bucket, ReactionFilter filter);
}
