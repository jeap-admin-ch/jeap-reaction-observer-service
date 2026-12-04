package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.frequency.DayRange;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ToolClockTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Zurich");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final LocalDate YESTERDAY = TODAY.minusDays(1);
    private final ToolClock clock = new ToolClock(Clock.fixed(TODAY.atTime(10, 0).atZone(ZONE).toInstant(), ZONE));

    @Test
    void daysOver_keepsTheDaysUpToYesterday() {
        DayRange days = new DayRange(TODAY.minusDays(30), YESTERDAY);
        assertThat(clock.daysOver(Optional.of(days))).contains(days);
    }

    @Test
    void daysOver_leavesOutTodayAggregatedByHand() {
        assertThat(clock.daysOver(Optional.of(new DayRange(TODAY.minusDays(30), TODAY))))
                .contains(new DayRange(TODAY.minusDays(30), YESTERDAY));
    }

    @Test
    void daysOver_isEmptyWhenOnlyTodayIsAggregated() {
        assertThat(clock.daysOver(Optional.of(new DayRange(TODAY, TODAY)))).isEmpty();
        assertThat(clock.daysOver(Optional.empty())).isEmpty();
    }
}
