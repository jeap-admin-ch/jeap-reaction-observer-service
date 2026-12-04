package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.frequency.DayRange;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Optional;

/**
 * The clock and the time zone of the tools: those of the service, in which the days of the counts are taken.
 */
@Component
class ToolClock {

    private final Clock clock;

    ToolClock() {
        this(Clock.systemDefaultZone());
    }

    ToolClock(Clock clock) {
        this.clock = clock;
    }

    ZoneId zone() {
        return clock.getZone();
    }

    Instant now() {
        return clock.instant();
    }

    LocalDate today() {
        return LocalDate.now(clock);
    }

    /**
     * The aggregated days the tools work on: those that are over. The nightly aggregation only aggregates days that
     * are over, but the aggregation of today can be triggered by hand; today's count is then the count so far, which
     * would be read as that of a whole day, and its reactions that have not run yet today as stopped.
     */
    Optional<DayRange> daysOver(Optional<DayRange> aggregatedDays) {
        LocalDate yesterday = today().minusDays(1);
        return aggregatedDays
                .filter(days -> !days.from().isAfter(yesterday))
                .map(days -> days.to().isAfter(yesterday) ? new DayRange(days.from(), yesterday) : days);
    }

    OffsetDateTime at(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, clock.getZone());
    }
}
