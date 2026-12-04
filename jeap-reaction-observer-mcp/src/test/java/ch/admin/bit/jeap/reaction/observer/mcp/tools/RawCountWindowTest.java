package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class RawCountWindowTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Zurich");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final Instant START_OF_TODAY = TODAY.atStartOfDay(ZONE).toInstant();
    private static final Instant START_OF_YESTERDAY = TODAY.minusDays(1).atStartOfDay(ZONE).toInstant();
    private static final Optional<LocalDate> STORED_SINCE_LAST_WEEK = Optional.of(TODAY.minusDays(7));

    @Test
    void yesterdayIsCompleteUntilTheHousekeepingRunsToday() {
        assertThat(window(2, 59, "0 0 3 * * *").completeFrom(STORED_SINCE_LAST_WEEK)).isEqualTo(START_OF_YESTERDAY);
    }

    @Test
    void onlyTodayIsCompleteOnceTheHousekeepingRan() {
        // the oldest stored day may have been deleted only in part
        assertThat(window(3, 0, "0 0 3 * * *").completeFrom(STORED_SINCE_LAST_WEEK)).isEqualTo(START_OF_TODAY);
    }

    @Test
    void doesNotDependOnStoredCounts() {
        assertThat(window(10, 0, "0 0 3 * * *").completeFrom(Optional.empty())).isEqualTo(START_OF_TODAY);
    }

    @Test
    void everyStoredCountIsCompleteWithoutHousekeeping() {
        assertThat(window(10, 0, "-").completeFrom(STORED_SINCE_LAST_WEEK))
                .isEqualTo(TODAY.minusDays(7).atStartOfDay(ZONE).toInstant());
        assertThat(window(10, 0, "-").completeFrom(Optional.empty())).isEqualTo(START_OF_TODAY);
    }

    private static RawCountWindow window(int hour, int minute, String cron) {
        Instant now = ZonedDateTime.of(TODAY.atTime(hour, minute), ZONE).toInstant();
        return new RawCountWindow(new ToolClock(Clock.fixed(now, ZONE)), cron);
    }
}
