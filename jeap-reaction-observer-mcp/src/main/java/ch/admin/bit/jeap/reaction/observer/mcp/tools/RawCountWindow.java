package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * From when the raw counts are complete, derived from their housekeeping rather than from the oldest count stored.
 * <p>
 * The housekeeping job deletes the counts of every day before today, and may stop at its maximum number of
 * deletions per run. So the oldest day still stored can be one it deleted in part, and its counts would be too
 * low. Today is never deleted; yesterday is complete until the first scheduled run of the job today. With the job
 * switched off ({@code -}), nothing is deleted and every stored count is complete.
 */
@Component
class RawCountWindow {

    static final String HOUSEKEEPING_CRON_PROPERTY =
            "jeap.reaction.observer.service.housekeeping-observed-reactions-cron-expression";

    private final ToolClock clock;
    private final CronExpression housekeeping;

    RawCountWindow(ToolClock clock, @Value("${" + HOUSEKEEPING_CRON_PROPERTY + ":-}") String cron) {
        this.clock = clock;
        this.housekeeping = cron == null || cron.isBlank() || "-".equals(cron.strip())
                ? null : CronExpression.parse(cron.strip());
    }

    /**
     * The first instant from which the raw counts are complete.
     *
     * @param firstStoredDay the day of the oldest raw count stored; only used when the housekeeping is switched off
     */
    Instant completeFrom(Optional<LocalDate> firstStoredDay) {
        LocalDate today = clock.today();
        ZonedDateTime startOfToday = today.atStartOfDay(clock.zone());
        if (housekeeping == null) {
            return firstStoredDay.filter(day -> day.isBefore(today))
                    .map(day -> day.atStartOfDay(clock.zone()).toInstant())
                    .orElse(startOfToday.toInstant());
        }
        ZonedDateTime firstRunToday = housekeeping.next(startOfToday.minusNanos(1));
        boolean ranToday = firstRunToday != null && firstRunToday.toLocalDate().equals(today)
                && !firstRunToday.toInstant().isAfter(clock.now());
        return ranToday ? startOfToday.toInstant() : startOfToday.minusDays(1).toInstant();
    }
}
