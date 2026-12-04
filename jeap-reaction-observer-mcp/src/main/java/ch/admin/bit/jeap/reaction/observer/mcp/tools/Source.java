package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.frequency.DayRange;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Where a tool result comes from and how current it is.
 *
 * @param name             name of the reaction observer instance (its MCP server name)
 * @param stage            the stage this instance observes
 * @param timeZone         the time zone of the service, in which a count's day is the day its reporting interval
 *                         started
 * @param retrievedAt      when the result was produced
 * @param graphRefreshedAt when the graph was built, or null before the first refresh
 * @param graphWindowFrom  the first day of the statistics window the graph holds the reactions of
 * @param aggregatedDays   the first and the last day with daily counts; only on the results of tools that read
 *                         counts, null on the others and before the first aggregation
 * @param rawCountsFrom    from when the raw counts are complete (see RawCountWindow); only on the results of tools
 *                         that read them
 */
public record Source(String name, String stage, String timeZone, OffsetDateTime retrievedAt,
                     OffsetDateTime graphRefreshedAt, LocalDate graphWindowFrom, DayRange aggregatedDays,
                     OffsetDateTime rawCountsFrom) {
}
