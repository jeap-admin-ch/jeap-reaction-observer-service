package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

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

    OffsetDateTime at(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, clock.getZone());
    }
}
