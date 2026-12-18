package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/**
 * The interval a report counts. Its start determines the day the counts are assigned to, in the time zone of the
 * service, as for the counts of the events; an interval across midnight is not split.
 */
@Schema(name = "ReportTimeframe", description = """
        The interval the report counts, as timestamps with an offset. Its start determines the day the counts are \
        assigned to, in the time zone of the service; an interval across midnight is not split. The end is not \
        before the start. Both are within 1970-01-01T00:00:00Z and the end of the year 9999.""")
public record ReportTimeframe(

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-11-20T10:05:00+01:00")
        OffsetDateTime start,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-11-20T10:10:00+01:00")
        OffsetDateTime end) {
}
