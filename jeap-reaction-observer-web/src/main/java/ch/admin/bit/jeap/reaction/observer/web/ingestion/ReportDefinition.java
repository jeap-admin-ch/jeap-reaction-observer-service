package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/** The structure of a reaction: its trigger and its actions. */
@Schema(name = "ReportDefinition", description = """
        The structure of a reaction: a trigger, actions, or both. A definition that breaks a rule of its \
        observations is skipped; the count of its entry is still stored if the reaction is known.""")
public record ReportDefinition(

        @Schema(example = "2026-11-20T10:05:12.345+01:00", description = """
                When the reporter identified the reaction. Stored for a reaction the service does not know yet; if \
                missing, the time the report is received. Within 1970-01-01T00:00:00Z and the end of the year 9999, \
                else the definition is skipped.""")
        OffsetDateTime identifiedAt,

        @Schema(description = "What triggered the reaction. A definition has a trigger, at least one action, or both.")
        ReportObservation trigger,

        @ArraySchema(schema = @Schema(implementation = ReportObservation.class),
                arraySchema = @Schema(description = "What the reaction did."))
        List<ReportObservation> actions) {
}
